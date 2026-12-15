/*
 * Licensed to the Apache Software Foundation (ASF) under one or more
 * contributor license agreements.  See the NOTICE file distributed with
 * this work for additional information regarding copyright ownership.
 * The ASF licenses this file to You under the Apache License, Version 2.0
 * (the "License"); you may not use this file except in compliance with
 * the License.  You may obtain a copy of the License at
 *
 *      http://www.apache.org/licenses/LICENSE-2.0
 *
 * Unless required by applicable law or agreed to in writing, software
 * distributed under the License is distributed on an "AS IS" BASIS,
 * WITHOUT WARRANTIES OR CONDITIONS OF ANY KIND, either express or implied.
 * See the License for the specific language governing permissions and
 * limitations under the License.
 */
package org.apache.camel.component.langchain4j.chunker;

import java.lang.reflect.InvocationTargetException;
import java.util.Map;

import dev.langchain4j.model.TokenCountEstimator;
import org.apache.camel.CamelContext;
import org.apache.camel.support.EndpointHelper;

/**
 * The token count estimators that the chunker knows by name: those that count the tokens of a model locally, from its
 * name. Any other estimator, such as one that calls a service and needs credentials, is given as a bean. The classes
 * are loaded by name, so the chunker needs no provider module unless one is used.
 */
final class TokenCountEstimators {

    record Known(String className, String artifact) {
    }

    static final Map<String, Known> KNOWN = Map.of(
            "open-ai", new Known(
                    "dev.langchain4j.model.openai.OpenAiTokenCountEstimator",
                    "dev.langchain4j:langchain4j-open-ai"),
            "azure-open-ai", new Known(
                    "dev.langchain4j.model.azure.AzureOpenAiTokenCountEstimator",
                    "dev.langchain4j:langchain4j-azure-open-ai"));

    private TokenCountEstimators() {
    }

    /**
     * The estimator of the tokenCountEstimator and modelName options, or null to count characters.
     */
    static TokenCountEstimator resolve(CamelContext camelContext, String estimator, String modelName) {
        boolean noEstimator = estimator == null || estimator.isBlank();
        boolean noModel = modelName == null || modelName.isBlank();
        if (noEstimator) {
            if (!noModel) {
                throw new IllegalArgumentException(
                        "The modelName '" + modelName + "' of the chunker needs tokenCountEstimator open-ai or"
                                                   + " azure-open-ai: without a token count estimator, the sizes are"
                                                   + " characters");
            }
            return null;
        }
        if (estimator.startsWith("#")) {
            if (!noModel) {
                throw new IllegalArgumentException(
                        "The chunker has the token count estimator bean " + estimator + " and the modelName '"
                                                   + modelName + "': modelName is only for open-ai and azure-open-ai,"
                                                   + " configure the model on the bean");
            }
            TokenCountEstimator bean
                    = EndpointHelper.resolveReferenceParameter(camelContext, estimator, TokenCountEstimator.class, true);
            if (bean == null) {
                throw new IllegalArgumentException(
                        "The tokenCountEstimator " + estimator + " of the chunker is not a LangChain4j"
                                                   + " TokenCountEstimator");
            }
            return bean;
        }
        Known known = KNOWN.get(estimator);
        if (known == null) {
            throw new IllegalArgumentException(
                    "Unknown tokenCountEstimator '" + estimator + "' of the chunker: use open-ai or azure-open-ai with"
                                               + " modelName, or a reference (#name) to a LangChain4j"
                                               + " TokenCountEstimator bean");
        }
        if (noModel) {
            throw new IllegalArgumentException(
                    "The tokenCountEstimator " + estimator + " of the chunker needs modelName, such as gpt-4o-mini");
        }
        Class<?> type = camelContext.getClassResolver().resolveClass(known.className());
        if (type == null) {
            throw new IllegalArgumentException(
                    "The tokenCountEstimator " + estimator + " of the chunker needs the Maven dependency "
                                               + known.artifact() + " (class " + known.className() + " not found)");
        }
        try {
            return (TokenCountEstimator) type.getConstructor(String.class).newInstance(modelName);
        } catch (InvocationTargetException e) {
            // such as an unknown model name
            throw new IllegalArgumentException(
                    "The tokenCountEstimator " + estimator + " of the chunker does not know the encoding of the model '"
                                               + modelName + "': " + e.getCause().getMessage(),
                    e.getCause());
        } catch (ReflectiveOperationException | LinkageError e) {
            throw new IllegalArgumentException(
                    "Cannot create the tokenCountEstimator " + estimator + " of the chunker (" + known.className()
                                               + "): " + e,
                    e);
        }
    }
}
