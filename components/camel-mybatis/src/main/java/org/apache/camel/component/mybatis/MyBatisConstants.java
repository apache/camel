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
package org.apache.camel.component.mybatis;

import org.apache.camel.spi.Metadata;

/**
 * MyBatis constants.
 */
public final class MyBatisConstants {

    // The schemes
    public static final String SCHEME_MYBATIS_BEAN = "mybatis-bean";
    public static final String SCHEME_MYBATIS = "mybatis";

    /**
     * The result that the producer sets: the row or the List of rows of a select, the count of rows of an insert,
     * update or delete (of the last run for a List), or for mybatis-bean what the method returns. A generated key is
     * not in it: MyBatis sets that key on the parameter object. With outputHeader, the result is in that header
     * instead.
     */
    @Metadata(label = "producer",
              description = "The result that the producer sets: the row or the List of rows of a select, the count of"
                            + " rows of an insert, update or delete (of the last run for a List), or for mybatis-bean what"
                            + " the method returns. A generated key is not in it: MyBatis sets that key on the parameter"
                            + " object. With outputHeader, the result is in that header instead.",
              javaType = "Object")
    public static final String MYBATIS_RESULT = "CamelMyBatisResult";
    /**
     * The ID of the mapped statement that ran, from the statement option, for example insertAccount. The consumer and
     * the producer set it.
     */
    @Metadata(description = "The ID of the mapped statement that ran, from the statement option, for example insertAccount."
                            + " The consumer and the producer set it.",
              javaType = "String", applicableFor = SCHEME_MYBATIS)
    public static final String MYBATIS_STATEMENT_NAME = "CamelMyBatisStatementName";

    private MyBatisConstants() {
        // Utility class
    }

}
