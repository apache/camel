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
package org.apache.camel.component.openfeature;

import org.apache.camel.spi.Metadata;

public final class OpenFeatureConstants {

    /**
     * The flag key to evaluate, in place of the flagKey option, for this message. Also read from an exchange property
     * of this name.
     */
    @Metadata(description = "The flag key to evaluate, in place of the flagKey option, for this message. Also read from an"
                            + " exchange property of this name.",
              javaType = "String",
              applicableFor = "openfeature")
    public static final String FLAG_KEY = "CamelOpenFeatureFlagKey";

    /**
     * The targeting key of the evaluation context, which identifies the subject of the evaluation (such as a user or an
     * order) for targeting rules and fractional rollouts. It overrides a targetingKey entry of the context map. Also
     * read from an exchange property of this name.
     */
    @Metadata(description = "The targeting key of the evaluation context, which identifies the subject of the evaluation (such"
                            + " as a user or an order) for targeting rules and fractional rollouts. It overrides a targetingKey"
                            + " entry of the context map. Also read from an exchange property of this name.",
              javaType = "String",
              applicableFor = "openfeature")
    public static final String TARGETING_KEY = "CamelOpenFeatureTargetingKey";

    /**
     * A Map with String keys whose entries become the attributes of the evaluation context, for the targeting rules of
     * the provider; a targetingKey entry sets the targeting key. Nested Map and List values become structures and
     * lists. It takes precedence over a Map body with contextFromBody. Also read from an exchange property of this
     * name.
     */
    @Metadata(description = "A Map with String keys whose entries become the attributes of the evaluation context, for the"
                            + " targeting rules of the provider; a targetingKey entry sets the targeting key. Nested Map and"
                            + " List values become structures and lists. It takes precedence over a Map body with"
                            + " contextFromBody. Also read from an exchange property of this name.",
              javaType = "java.util.Map", applicableFor = "openfeature")
    public static final String EVALUATION_CONTEXT = "CamelOpenFeatureEvaluationContext";

    /**
     * The type of flag evaluation for this message: boolean, isEnabled or variant (ignoring case). It overrides the
     * evaluationType path and option. Also read from an exchange property of this name.
     */
    @Metadata(description = "The type of flag evaluation for this message: boolean, isEnabled or variant (ignoring case). It"
                            + " overrides the evaluationType path and option. Also read from an exchange property of this"
                            + " name.",
              javaType = "String", applicableFor = "openfeature")
    public static final String EVALUATION_TYPE = "CamelOpenFeatureEvaluationType";

    /**
     * The variant of the flag that the provider returned, such as on or off. Not set when the provider returns no
     * variant, for example after an error.
     */
    @Metadata(description = "The variant of the flag that the provider returned, such as on or off. Not set when the provider"
                            + " returns no variant, for example after an error.",
              javaType = "String", applicableFor = "openfeature")
    public static final String EVALUATION_VARIANT = "CamelOpenFeatureVariant";

    /**
     * The reason that the provider gave for the value, such as STATIC, TARGETING_MATCH, DEFAULT or ERROR.
     */
    @Metadata(description = "The reason that the provider gave for the value, such as STATIC, TARGETING_MATCH, DEFAULT or"
                            + " ERROR.",
              javaType = "String", applicableFor = "openfeature")
    public static final String EVALUATION_REASON = "CamelOpenFeatureReason";

    /**
     * The error code when the flag could not be evaluated and the default value was returned, such as FLAG_NOT_FOUND,
     * TYPE_MISMATCH or PROVIDER_NOT_READY. Not set when the evaluation succeeded.
     */
    @Metadata(description = "The error code when the flag could not be evaluated and the default value was returned, such as"
                            + " FLAG_NOT_FOUND, TYPE_MISMATCH or PROVIDER_NOT_READY. Not set when the evaluation succeeded.",
              javaType = "String", applicableFor = "openfeature")
    public static final String EVALUATION_ERROR_CODE = "CamelOpenFeatureErrorCode";

    private OpenFeatureConstants() {
    }
}
