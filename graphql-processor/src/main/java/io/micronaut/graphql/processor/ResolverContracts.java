/*
 * Copyright 2017-2026 original authors
 *
 * Licensed under the Apache License, Version 2.0 (the "License");
 * you may not use this file except in compliance with the License.
 * You may obtain a copy of the License at
 *
 * https://www.apache.org/licenses/LICENSE-2.0
 *
 * Unless required by applicable law or agreed to in writing, software
 * distributed under the License is distributed on an "AS IS" BASIS,
 * WITHOUT WARRANTIES OR CONDITIONS OF ANY KIND, either express or implied.
 * See the License for the specific language governing permissions and
 * limitations under the License.
 */
package io.micronaut.graphql.processor;

import io.micronaut.core.annotation.AnnotationMetadata;
import io.micronaut.graphql.annotation.Argument;
import io.micronaut.graphql.annotation.Field;
import io.micronaut.graphql.annotation.GraphQLApi;
import io.micronaut.graphql.annotation.Mutation;
import io.micronaut.graphql.annotation.Query;
import io.micronaut.graphql.annotation.Subscription;
import io.micronaut.inject.ast.ClassElement;
import io.micronaut.inject.ast.Element;
import io.micronaut.inject.ast.ElementQuery;
import io.micronaut.inject.ast.MethodElement;
import io.micronaut.inject.ast.ParameterElement;
import io.micronaut.inject.visitor.VisitorContext;

import java.lang.annotation.Annotation;
import java.util.Arrays;
import java.util.List;
import java.util.Objects;
import java.util.Set;
import java.util.stream.Collectors;
import java.util.stream.Stream;

/**
 * Gives the methods of {@link GraphQLApi} classes the annotations of their contracts: the methods
 * they implement of interfaces that are not {@link GraphQLApi} types themselves. A method takes all
 * the annotations of this library, its parameters' included, or none.
 *
 * @since 6.0.0
 */
final class ResolverContracts {

    private static final String ANNOTATIONS = Query.class.getPackageName() + ".";
    private static final List<Class<? extends Annotation>> KINDS = List.of(Query.class, Mutation.class, Subscription.class, Field.class);
    /**
     * The annotations of MicroProfile GraphQL that are mapped onto those that declare a resolver
     * method. A method does not take them from an interface.
     */
    private static final List<String> MICROPROFILE = List.of("org.eclipse.microprofile.graphql.Query",
            "org.eclipse.microprofile.graphql.Mutation", "org.eclipse.microprofile.graphql.Source", "io.smallrye.graphql.api.Subscription");

    private ResolverContracts() {
    }

    /**
     * Copies the annotations of the contract of a method onto it, unless the method, or one of its
     * parameters, has one of its own, or a superclass that is a {@link GraphQLApi} class has the method.
     *
     * @param method   a method of a {@link GraphQLApi} class
     * @param context  the visitor context
     * @param reporter what a problem is reported to
     */
    static void apply(MethodElement method, VisitorContext context, ResolverMethodBinder.Reporter reporter) {
        // a Groovy property: its accessor overrides nothing yet, and takes no annotations
        if (method.isSynthetic() && isDeclaredByContract(method)) {
            reporter.fail(method.getOwningType().getName() + " implements " + method.getName() + " of an interface with a property,"
                    + " which takes no annotations from it. Write the getter " + method.getName() + " instead", method.getOwningType());
            return;
        }
        if (isAnnotated(method)) {
            return;
        }
        List<MethodElement> overridden = overridden(method, context);
        List<MethodElement> contracts = contracts(overridden);
        if (contracts.isEmpty() || isInherited(method, overridden)) {
            return;
        }
        if (contracts.size() > 1) {
            reporter.fail(contracts.stream().map(contract -> contract.getDeclaringType().getName()).collect(Collectors.joining(" and "))
                    + " both declare the resolver method " + method.getName() + " of " + method.getOwningType().getName()
                    + ". Annotate the method of the class, which then takes no annotations from them", method);
        }
        ParameterElement[] parameters = method.getParameters();
        ParameterElement[] declared = contracts.get(0).getParameters();
        copy(contracts.get(0), method);
        for (int i = 0; i < parameters.length; i++) {
            checkOrder(method, parameters[i], declared, i, context, reporter);
            copy(declared[i], parameters[i]);
        }
    }

    /**
     * Says which resolver methods of its contracts a class does not implement, though it has a
     * method of the name, as when a field got another argument. The compiler says so too, but it
     * does not get to when the processor reports an error, such as that no method resolves the
     * field.
     *
     * @param type    a {@link GraphQLApi} class
     * @param context the visitor context
     * @return a message for each such method
     */
    static List<String> unimplemented(ClassElement type, VisitorContext context) {
        if (type.isAbstract() || type.isInterface()) {
            return List.of();
        }
        return Stream.<ClassElement>iterate(type, Objects::nonNull, superclass -> superclass.getSuperType().orElse(null))
                .flatMap(superclass -> superclass.getInterfaces().stream())
                .flatMap(contract -> contract.getEnclosedElements(ElementQuery.ALL_METHODS.onlyAbstract()).stream())
                .filter(ResolverContracts::isContract)
                .flatMap(contract -> mismatch(type, contract, context))
                .distinct()
                .toList();
    }

    /**
     * @return the message for a contract method that none of the methods of the class with its name
     * implements, if there is one. Without a method of the name, what implements it may be what the
     * processor does not see, as a Kotlin delegate is in KSP, so that is left to the compiler
     */
    private static Stream<String> mismatch(ClassElement type, MethodElement contract, VisitorContext context) {
        List<MethodElement> namesakes = type.getEnclosedElements(ElementQuery.ALL_METHODS.onlyConcrete().named(contract.getName()));
        // a method with annotations of its own takes none of the contract, and with the same parameters
        // something else is wrong
        if (namesakes.isEmpty() || namesakes.stream().anyMatch(method -> method.overrides(contract) || isAnnotated(method)
                || parameterTypes(method).equals(parameterTypes(contract)))) {
            return Stream.empty();
        }
        return Stream.of(type.getName() + " does not implement the resolver method " + contract.getGenericReturnType().getSimpleName() + " "
                + signature(contract) + " of " + contract.getDeclaringType().getName() + ". Its " + signature(namesakes.get(0))
                + " has other parameters, so it takes no annotations from the interface");
    }

    private static List<String> parameterTypes(MethodElement method) {
        return Arrays.stream(method.getParameters())
                .map(ParameterElement::getGenericType)
                .map(type -> type.getName() + "[]".repeat(type.getArrayDimensions()))
                .toList();
    }

    private static String signature(MethodElement method) {
        return method.getName() + Arrays.stream(method.getParameters())
                .map(parameter -> parameter.getGenericType().getSimpleName()
                        + "[]".repeat(parameter.getGenericType().getArrayDimensions()) + " " + parameter.getName())
                .collect(Collectors.joining(", ", "(", ")"));
    }

    /**
     * Warns of a method with annotations of this library, none of which makes it a resolver, where
     * a contract declares one: the method of the class, or one of an interface that overrides the
     * contract.
     *
     * @param method  a method of a {@link GraphQLApi} class
     * @param context the visitor context
     */
    static void warn(MethodElement method, VisitorContext context) {
        List<MethodElement> overridden = overridden(method, context);
        List<MethodElement> contracts = contracts(overridden);
        if (contracts.isEmpty() || isInherited(method, overridden)) {
            return;
        }
        MethodElement contract = contracts.get(0);
        String type = contract.getDeclaringType().getName();
        Stream.concat(Stream.of(method), overridden.stream()
                        .filter(other -> other.getDeclaringType().isInterface() && other.getDeclaringType().isAssignable(type)))
                .filter(other -> isAnnotated(other) && KINDS.stream().noneMatch(other::hasStereotype))
                .findFirst()
                .ifPresent(other -> context.warn(other.getDeclaringType().getName() + "." + method.getName() + " takes nothing from "
                        + type + "." + method.getName() + ", as none of its annotations makes it a resolver method. Repeat the"
                        + " annotations of this library that the latter and its parameters have", method));
    }

    /**
     * Fails for a parameter with the name of another argument than the one that the contract gives
     * it, as when the arguments of a contract changed their order and the parameters of its
     * implementation did not. The contract may name its own parameter so too.
     */
    private static void checkOrder(MethodElement method, ParameterElement parameter, ParameterElement[] declared, int index,
                                   VisitorContext context, ResolverMethodBinder.Reporter reporter) {
        String name = parameter.getName();
        String argument = argumentName(declared[index]);
        if (!argument.isEmpty() && !argument.equals(name) && !declared[index].getName().equals(name)
                && ParameterNames.problem(declared[index], index, context) == null
                && Arrays.stream(declared).anyMatch(other -> argumentName(other).equals(name))) {
            reporter.fail("The parameter " + name + " of " + method.getOwningType().getName() + "." + method.getName() + " gets the argument "
                    + argument + " of " + declared[index].getMethodElement().getDeclaringType().getName() + ", which gives the argument "
                    + name + " to another parameter. Put the parameters in the order of the interface, or rename this one", parameter);
        }
    }

    /**
     * @return the name that the annotations of a parameter give its argument, or an empty string
     */
    private static String argumentName(ParameterElement parameter) {
        return parameter.stringValue(Argument.class).filter(s -> !s.isEmpty()).orElseGet(() -> JavaTypes.graphQLName(parameter, ""));
    }

    private static boolean isDeclaredByContract(MethodElement method) {
        for (ClassElement type = method.getOwningType(); type != null; type = type.getSuperType().orElse(null)) {
            if (type.getInterfaces().stream()
                    .flatMap(contract -> contract.getEnclosedElements(ElementQuery.ALL_METHODS.named(method.getName())).stream())
                    .anyMatch(declared -> declared.getParameters().length == method.getParameters().length && isContract(declared))) {
                return true;
            }
        }
        return false;
    }

    /**
     * @return the methods that the method overrides, with those that javac does not tell of in a
     * stub of kapt
     */
    private static List<MethodElement> overridden(MethodElement method, VisitorContext context) {
        Stream<MethodElement> overridden = method.getOverriddenMethods().stream();
        return context.getLanguage() == VisitorContext.Language.JAVA
                ? Stream.concat(overridden, KaptStubs.implemented(method, context)).toList()
                : overridden.toList();
    }

    /**
     * @return the methods of interfaces, of those that a method overrides, that declare a resolver
     * method, without those that another one of them overrides
     */
    private static List<MethodElement> contracts(List<MethodElement> overridden) {
        List<MethodElement> declaring = overridden.stream().filter(ResolverContracts::isContract).toList();
        return declaring.stream().filter(contract -> declaring.stream().noneMatch(other -> {
            String type = contract.getDeclaringType().getName();
            return !other.getDeclaringType().getName().equals(type) && other.getDeclaringType().isAssignable(type);
        })).toList();
    }

    private static boolean isContract(MethodElement method) {
        ClassElement type = method.getDeclaringType();
        return type.isInterface() && !type.hasStereotype(GraphQLApi.class)
                && KINDS.stream().anyMatch(method::hasStereotype)
                && elements(method).noneMatch(element -> MICROPROFILE.stream().anyMatch(element::hasAnnotation));
    }

    /**
     * @return whether a superclass of the bean that is a {@link GraphQLApi} class has the method
     */
    private static boolean isInherited(MethodElement method, List<MethodElement> overridden) {
        List<String> declaring = Stream.concat(Stream.of(method), overridden.stream())
                .map(declared -> declared.getDeclaringType().getName()).toList();
        for (ClassElement type = method.getOwningType().getSuperType().orElse(null); type != null; type = type.getSuperType().orElse(null)) {
            if (type.hasStereotype(GraphQLApi.class) && declaring.stream().anyMatch(type::isAssignable)) {
                return true;
            }
        }
        return false;
    }

    /**
     * @return whether the method, or one of its parameters, has an annotation that {@link #names} gives
     */
    private static boolean isAnnotated(MethodElement method) {
        return elements(method).anyMatch(element -> !names(element.getDeclaredMetadata()).isEmpty());
    }

    private static void copy(Element from, Element to) {
        AnnotationMetadata annotations = from.getDeclaredMetadata();
        names(annotations).forEach(name -> to.annotate(annotations.getAnnotation(name)));
    }

    private static Stream<Element> elements(MethodElement method) {
        return Stream.concat(Stream.of(method), Arrays.<Element>stream(method.getParameters()));
    }

    /**
     * @return the names of the annotations of this library, and of those that are declared with one
     * that makes a method a resolver
     */
    private static Set<String> names(AnnotationMetadata element) {
        return Stream.concat(element.getAnnotationNames().stream().filter(name -> name.startsWith(ANNOTATIONS)),
                KINDS.stream().flatMap(kind -> element.getAnnotationNamesByStereotype(kind).stream())).collect(Collectors.toSet());
    }
}
