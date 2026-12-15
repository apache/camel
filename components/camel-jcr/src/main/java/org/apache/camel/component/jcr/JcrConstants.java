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
package org.apache.camel.component.jcr;

import org.apache.camel.spi.Metadata;

/**
 * JCR Constants.
 */
public final class JcrConstants {

    /**
     * Property key for specifying the name of a node in the repository
     */
    public static final String JCR_INSERT = "CamelJcrInsert";
    public static final String JCR_GET_BY_ID = "CamelJcrGetById";
    /**
     * The name of the node that the insert operation creates or updates below the base node. It can be a relative path
     * such as a/b/node: the nodes of the path that do not exist are created. Characters that are not allowed in a JCR
     * name are escaped.
     */
    @Metadata(label = "producer",
              description = "The name of the node that the insert operation creates or updates below the base node. It can be"
                            + " a relative path such as a/b/node: the nodes of the path that do not exist are created."
                            + " Characters that are not allowed in a JCR name are escaped.",
              javaType = "String",
              defaultValue = "The exchange id")
    public static final String JCR_NODE_NAME = "CamelJcrNodeName";
    /**
     * The operation to perform: CamelJcrInsert stores the message headers as the properties of a node below the base
     * node, adds the mix:referenceable mixin to it, and sets its identifier as the message body; CamelJcrGetById reads
     * the node whose identifier is the message body, and sets its properties as message headers. Integer and Long
     * headers are stored as LONG, Double as DOUBLE, and BigDecimal as DECIMAL. Single-valued LONG, DOUBLE and DECIMAL
     * properties are returned as Long, Double and BigDecimal headers respectively. Other numeric header types are not
     * supported by the built-in JCR converters.
     */
    @Metadata(label = "producer",
              description = "The operation to perform: " + JCR_INSERT + " stores the message headers as the properties"
                            + " of a node below the base node, adds the mix:referenceable mixin to it, and sets its"
                            + " identifier as the message body; " + JCR_GET_BY_ID + " reads the node whose identifier is"
                            + " the message body, and sets its properties as message headers. Integer and Long headers are"
                            + " stored as LONG, Double as DOUBLE, and BigDecimal as DECIMAL. Single-valued LONG, DOUBLE and"
                            + " DECIMAL properties are returned as Long, Double and BigDecimal headers respectively."
                            + " Other numeric header types are not supported by the built-in JCR converters.",
              javaType = "String", defaultValue = JCR_INSERT)
    public static final String JCR_OPERATION = "CamelJcrOperation";
    /**
     * The primary node type, such as nt:folder, of the nodes that the insert operation creates for the node name,
     * including the missing nodes of its path. An existing node keeps its type. When not set, the repository chooses
     * the type from the definition of the parent node.
     */
    @Metadata(label = "producer",
              description = "The primary node type, such as nt:folder, of the nodes that the insert operation creates for"
                            + " the node name, including the missing nodes of its path. An existing node keeps its type."
                            + " When not set, the repository chooses the type from the definition of the parent node.",
              javaType = "String")
    public static final String JCR_NODE_TYPE = "CamelJcrNodeType";

    private JcrConstants() {
        // Utility class
    }
}
