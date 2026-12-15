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
package org.apache.camel.component.fop;

import org.apache.camel.spi.Metadata;

public interface FopConstants {
    /**
     * The prefix of the headers that set the metadata and rendering options of the document, one header per option,
     * such as CamelFop.Render.author or CamelFop.Render.creationDate. The option name is matched case-insensitively and
     * the value is converted to the type of the option; an unknown option is ignored with a WARN.
     */
    @Metadata(description = "The prefix of the headers that set the metadata and rendering options of the document, one"
                            + " header per option, such as CamelFop.Render.author or CamelFop.Render.creationDate. The"
                            + " option name is matched case-insensitively and the value is converted to the type of the"
                            + " option; an unknown option is ignored with a WARN.",
              javaType = "Object")
    String CAMEL_FOP_RENDER = "CamelFop.Render.";
    /**
     * The prefix of the headers that encrypt the PDF document, one header per PDF encryption parameter, such as
     * CamelFop.Encrypt.userPassword or CamelFop.Encrypt.allowPrint. The parameter name is matched case-insensitively;
     * an unknown parameter is ignored with a WARN.
     */
    @Metadata(description = "The prefix of the headers that encrypt the PDF document, one header per PDF encryption"
                            + " parameter, such as CamelFop.Encrypt.userPassword or CamelFop.Encrypt.allowPrint. The"
                            + " parameter name is matched case-insensitively; an unknown parameter is ignored with a WARN.",
              javaType = "Object")
    String CAMEL_FOP_ENCRYPT = "CamelFop.Encrypt.";
    /**
     * The prefix of the headers that are put, without the prefix, in the renderer options of the FOP user agent
     * (FOUserAgent.getRendererOptions()), with their values as they are.
     */
    @Metadata(description = "The prefix of the headers that are put, without the prefix, in the renderer options of the"
                            + " FOP user agent (FOUserAgent.getRendererOptions()), with their values as they are.",
              javaType = "Object")
    String CAMEL_FOP_RENDERER_OPTIONS = "CamelFop.RendererOptions.";
    /**
     * The output format of this message, which overrides the outputType of the endpoint. Either a name, such as pdf or
     * png, or a MIME type that Apache FOP supports, such as application/pdf, which is passed to FOP as is.
     */
    @Metadata(description = "The output format of this message, which overrides the outputType of the endpoint. Either a"
                            + " name, such as pdf or png, or a MIME type that Apache FOP supports, such as application/pdf,"
                            + " which is passed to FOP as is.",
              javaType = "String")
    String CAMEL_FOP_OUTPUT_FORMAT = "CamelFop.Output.Format";
}
