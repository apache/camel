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
package org.apache.camel.component.aws.parameterstore;

import org.apache.camel.spi.Metadata;

/**
 * Constants used in Camel AWS Parameter Store module
 */
public interface ParameterStoreConstants {
    /**
     * The operation that the producer performs. It replaces the operation option.
     */
    @Metadata(description = "The operation that the producer performs. It replaces the operation option.",
              javaType = "org.apache.camel.component.aws.parameterstore.ParameterStoreOperations")
    String OPERATION = "CamelAwsParameterStoreOperation";
    /**
     * The maximum number of items in the response of getParametersByPath (1 to 10), describeParameters and
     * getParameterHistory (1 to 50). Parameter Store can return fewer items and a nextToken in the response: the
     * producer does not request the next pages. To read them, send the request with pojoRequest=true and the nextToken.
     */
    @Metadata(description = "The maximum number of items in the response of getParametersByPath (1 to 10),"
                            + " describeParameters and getParameterHistory (1 to 50). Parameter Store can return fewer"
                            + " items and a nextToken in the response: the producer does not request the next pages. To read"
                            + " them, send the request with pojoRequest=true and the nextToken.",
              javaType = "Integer")
    String MAX_RESULTS = "CamelAwsParameterStoreMaxResults";
    /**
     * The name of the parameter, such as /myapp/config/endpoint, which getParameter, putParameter, deleteParameter and
     * getParameterHistory require. getParameter and getParameterHistory also accept the ARN of the parameter, and
     * getParameter a version or label selector after the name, such as /myapp/config/endpoint:3.
     */
    @Metadata(description = "The name of the parameter, such as /myapp/config/endpoint, which getParameter, putParameter,"
                            + " deleteParameter and getParameterHistory require. getParameter and getParameterHistory also"
                            + " accept the ARN of the parameter, and getParameter a version or label selector after the"
                            + " name, such as /myapp/config/endpoint:3.",
              javaType = "String")
    String PARAMETER_NAME = "CamelAwsParameterStoreName";
    /**
     * The names of the parameters, separated by commas, which getParameters and deleteParameters require. Spaces around
     * the names are trimmed and empty names are ignored. Parameter Store accepts at most 10 names in one request. The
     * names that Parameter Store does not find or cannot use are listed in the invalidParameters() of the response.
     */
    @Metadata(description = "The names of the parameters, separated by commas, which getParameters and deleteParameters"
                            + " require. Spaces around the names are trimmed and empty names are ignored. Parameter Store"
                            + " accepts at most 10 names in one request. The names that Parameter Store does not find or"
                            + " cannot use are listed in the invalidParameters() of the response.",
              javaType = "String")
    String PARAMETER_NAMES = "CamelAwsParameterStoreNames";
    /**
     * The description of the parameter that putParameter creates or updates, of at most 1024 characters.
     */
    @Metadata(description = "The description of the parameter that putParameter creates or updates, of at most 1024"
                            + " characters.",
              javaType = "String")
    String PARAMETER_DESCRIPTION = "CamelAwsParameterStoreDescription";
    /**
     * The value of the parameter that putParameter creates or updates. If not set, the body is used as text. For a
     * StringList parameter, the items are separated by commas. The value is limited to 4 KB in the Standard tier and to
     * 8 KB in the Advanced tier.
     */
    @Metadata(description = "The value of the parameter that putParameter creates or updates. If not set, the body is"
                            + " used as text. For a StringList parameter, the items are separated by commas. The value is"
                            + " limited to 4 KB in the Standard tier and to 8 KB in the Advanced tier.",
              javaType = "String")
    String PARAMETER_VALUE = "CamelAwsParameterStoreValue";
    /**
     * The type of the parameter that putParameter creates: String, StringList or SecureString, in any case. Another
     * value fails the exchange. Parameter Store requires it when it creates a parameter, and not when it updates one.
     */
    @Metadata(description = "The type of the parameter that putParameter creates: String, StringList or SecureString,"
                            + " in any case. Another value fails the exchange. Parameter Store requires it when it creates a"
                            + " parameter, and not when it updates one.",
              javaType = "String")
    String PARAMETER_TYPE = "CamelAwsParameterStoreType";
    /**
     * The hierarchy whose parameters getParametersByPath returns, which it requires. It starts with a forward slash,
     * such as /myapp/config, and does not include the last part of the parameter names.
     */
    @Metadata(description = "The hierarchy whose parameters getParametersByPath returns, which it requires. It starts with"
                            + " a forward slash, such as /myapp/config, and does not include the last part of the parameter"
                            + " names.",
              javaType = "String")
    String PARAMETER_PATH = "CamelAwsParameterStorePath";
    /**
     * Whether getParameter, getParameters, getParametersByPath and getParameterHistory return the values of
     * SecureString parameters decrypted. If not set, Parameter Store returns them encrypted. It has no effect on String
     * and StringList parameters.
     */
    @Metadata(description = "Whether getParameter, getParameters, getParametersByPath and getParameterHistory return the"
                            + " values of SecureString parameters decrypted. If not set, Parameter Store returns them"
                            + " encrypted. It has no effect on String and StringList parameters.",
              javaType = "Boolean")
    String WITH_DECRYPTION = "CamelAwsParameterStoreWithDecryption";
    /**
     * Whether getParametersByPath returns the parameters of every level below the path, not only those directly below
     * it.
     */
    @Metadata(description = "Whether getParametersByPath returns the parameters of every level below the path, not only"
                            + " those directly below it.",
              javaType = "Boolean")
    String RECURSIVE = "CamelAwsParameterStoreRecursive";
    /**
     * Whether putParameter replaces the value of a parameter that exists, as a new version of it. If not set, Parameter
     * Store fails the request with ParameterAlreadyExists when the parameter exists.
     */
    @Metadata(description = "Whether putParameter replaces the value of a parameter that exists, as a new version of it."
                            + " If not set, Parameter Store fails the request with ParameterAlreadyExists when the parameter"
                            + " exists.",
              javaType = "Boolean")
    String OVERWRITE = "CamelAwsParameterStoreOverwrite";
    /**
     * The version of the parameter, which the producer sets after getParameter (the version that was read) and
     * putParameter (the version that was created).
     */
    @Metadata(description = "The version of the parameter, which the producer sets after getParameter (the version that"
                            + " was read) and putParameter (the version that was created).",
              javaType = "Long")
    String PARAMETER_VERSION = "CamelAwsParameterStoreVersion";
    /**
     * The KMS key that putParameter uses to encrypt a SecureString parameter, as a key ID, a key ARN or an alias such
     * as alias/my-key. If not set, Parameter Store uses the AWS managed key of the account for Parameter Store.
     */
    @Metadata(description = "The KMS key that putParameter uses to encrypt a SecureString parameter, as a key ID, a key ARN or"
                            + " an alias such as alias/my-key. If not set, Parameter Store uses the AWS managed key of the"
                            + " account for Parameter Store.",
              javaType = "String")
    String KMS_KEY_ID = "CamelAwsParameterStoreKmsKeyId";
    /**
     * The tier of the parameter that putParameter creates or updates: Standard, Advanced or Intelligent-Tiering, in any
     * case. Another value fails the exchange. If not set, Parameter Store uses the default tier of the account, which
     * is Standard unless it was changed. An Advanced parameter cannot be changed back to Standard.
     */
    @Metadata(description = "The tier of the parameter that putParameter creates or updates: Standard, Advanced or"
                            + " Intelligent-Tiering, in any case. Another value fails the exchange. If not set, Parameter"
                            + " Store uses the default tier of the account, which is Standard unless it was changed. An"
                            + " Advanced parameter cannot be changed back to Standard.",
              javaType = "String")
    String PARAMETER_TIER = "CamelAwsParameterStoreTier";
}
