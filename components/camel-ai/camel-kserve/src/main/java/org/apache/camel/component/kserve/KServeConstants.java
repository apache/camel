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
package org.apache.camel.component.kserve;

import org.apache.camel.spi.Metadata;

/**
 * Constants used in Camel KServe component.
 */
public interface KServeConstants {

    /**
     * The name of the model that the infer, model/ready and model/metadata apis call. It overrides the modelName
     * option; a model name set in the protobuf request of the body overrides it.
     */
    @Metadata(description = "The name of the model that the infer, model/ready and model/metadata apis call. It"
                            + " overrides the modelName option; a model name set in the protobuf request of the body"
                            + " overrides it.",
              javaType = "String")
    String MODEL_NAME = "CamelKServeModelName";

    /**
     * The version of the model that the infer, model/ready and model/metadata apis call. It overrides the modelVersion
     * option; a model version set in the protobuf request of the body overrides it.
     */
    @Metadata(description = "The version of the model that the infer, model/ready and model/metadata apis call. It"
                            + " overrides the modelVersion option; a model version set in the protobuf request of the"
                            + " body overrides it.",
              javaType = "String")
    String MODEL_VERSION = "CamelKServeModelVersion";

}
