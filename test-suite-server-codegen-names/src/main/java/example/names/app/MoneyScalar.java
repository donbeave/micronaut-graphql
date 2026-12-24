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
package example.names.app;

import graphql.GraphQLContext;
import graphql.execution.CoercedVariables;
import graphql.language.FloatValue;
import graphql.language.Value;
import graphql.schema.Coercing;
import graphql.schema.GraphQLScalarType;
import io.micronaut.graphql.binding.GraphQLScalarProvider;
import jakarta.inject.Singleton;

import java.math.BigDecimal;
import java.util.Collection;
import java.util.List;
import java.util.Locale;

@Singleton
class MoneyScalar implements GraphQLScalarProvider {

    @Override
    public Collection<GraphQLScalarType> getScalars() {
        return List.of(GraphQLScalarType.newScalar().name("Money").coercing(new Coercing<BigDecimal, String>() {
            @Override
            public String serialize(Object value, GraphQLContext context, Locale locale) {
                return value.toString();
            }

            @Override
            public BigDecimal parseValue(Object input, GraphQLContext context, Locale locale) {
                return new BigDecimal(input.toString());
            }

            @Override
            public BigDecimal parseLiteral(Value<?> input, CoercedVariables variables, GraphQLContext context, Locale locale) {
                return ((FloatValue) input).getValue();
            }
        }).build());
    }
}
