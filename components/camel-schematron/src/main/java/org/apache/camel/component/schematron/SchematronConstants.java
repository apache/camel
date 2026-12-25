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
package org.apache.camel.component.schematron;

import org.apache.camel.spi.Metadata;

/**
 * The headers of the schematron component.
 */
public final class SchematronConstants {

    /**
     * Set by the producer after it validated the body: FAILED when the report has a failed assertion (an
     * svrl:failed-assert element), otherwise SUCCESS. When the abort option is true, a failed validation also throws a
     * SchematronValidationException.
     */
    @Metadata(label = "producer",
              description = "Set by the producer after it validated the body: FAILED when the report has a failed"
                            + " assertion (an svrl:failed-assert element), otherwise SUCCESS. When the abort option is true,"
                            + " a failed validation also throws a SchematronValidationException.",
              javaType = "String")
    public static final String VALIDATION_STATUS = "CamelSchematronValidationStatus";
    /**
     * Set by the producer after it validated the body: the validation report, a Schematron Validation Report Language
     * (SVRL) document as an XML String.
     */
    @Metadata(label = "producer",
              description = "Set by the producer after it validated the body: the validation report, a Schematron"
                            + " Validation Report Language (SVRL) document as an XML String.",
              javaType = "String")
    public static final String VALIDATION_REPORT = "CamelSchematronValidationReport";

    private SchematronConstants() {
    }
}
