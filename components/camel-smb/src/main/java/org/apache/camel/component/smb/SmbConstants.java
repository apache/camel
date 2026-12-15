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
package org.apache.camel.component.smb;

import org.apache.camel.Exchange;
import org.apache.camel.spi.Metadata;

public class SmbConstants {

    /**
     * A {@code long} value containing the file size.
     */
    @Metadata(label = "consumer", description = "A `long` value containing the file size.", javaType = "long", important = true)
    public static final String FILE_LENGTH = Exchange.FILE_LENGTH;
    /**
     * The last modified time of the file (the SMB last write time), in milliseconds since the epoch.
     */
    @Metadata(label = "consumer",
              description = "The last modified time of the file (the SMB last write time), in milliseconds since the epoch.",
              javaType = "long")
    public static final String FILE_LAST_MODIFIED = Exchange.FILE_LAST_MODIFIED;
    /**
     * Only the file name (the name with no leading paths).
     */
    @Metadata(label = "consumer", description = "Only the file name (the name with no leading paths).", javaType = "String")
    public static final String FILE_NAME_ONLY = Exchange.FILE_NAME_ONLY;
    /**
     * (producer) The name of the file to write, relative to the endpoint directory: a {@code String}, or an {@code
     * Expression} object that is evaluated (an expression in a {@code String} is not evaluated). When the fileName
     * option is set, that is used instead, unless the header is an {@code Expression}. When neither is set, Camel
     * generates a name from the message ID. (consumer) The name of the consumed file, as a path relative to the
     * starting directory.
     */
    @Metadata(description = "(producer) The name of the file to write, relative to the endpoint directory: a `String`,"
                            + " or an `Expression` object that is evaluated (an expression in a `String` is not evaluated)."
                            + " When the fileName option is set, that is used instead, unless the header is an `Expression`."
                            + " When neither is set, Camel generates a name from the message ID. (consumer) The name of the"
                            + " consumed file, as a path relative to the starting directory.",
              javaType = "String", important = true)
    public static final String FILE_NAME = Exchange.FILE_NAME;
    /**
     * The name of the consumed file, as a path relative to the starting directory (the value of {@code CamelFileName}
     * when the file was consumed).
     */
    @Metadata(label = "consumer",
              description = "The name of the consumed file, as a path relative to the starting directory (the value of"
                            + " `CamelFileName` when the file was consumed).",
              javaType = "String")
    public static final String FILE_NAME_CONSUMED = Exchange.FILE_NAME_CONSUMED;
    /**
     * Whether the path of the consumed file is absolute (starts with a slash). Normally {@code false}, as the consumer
     * lists the files with paths relative to the root of the share.
     */
    @Metadata(label = "consumer",
              description = "Whether the path of the consumed file is absolute (starts with a slash). Normally `false`,"
                            + " as the consumer lists the files with paths relative to the root of the share.",
              javaType = "Boolean")
    public static final String FILE_ABSOLUTE = "CamelFileAbsolute";
    /**
     * The path of the consumed file from the root of the share, including the starting directory.
     */
    @Metadata(label = "consumer",
              description = "The path of the consumed file from the root of the share, including the starting directory.",
              javaType = "String")
    public static final String FILE_ABSOLUTE_PATH = "CamelFileAbsolutePath";
    /**
     * The path of the consumed file: the starting directory followed by the relative path of the file.
     */
    @Metadata(label = "consumer",
              description = "The path of the consumed file: the starting directory followed by the relative path of the"
                            + " file.",
              javaType = "String")
    public static final String FILE_PATH = Exchange.FILE_PATH;
    /**
     * The path of the consumed file relative to the starting directory.
     */
    @Metadata(label = "consumer", description = "The path of the consumed file relative to the starting directory.",
              javaType = "String")
    public static final String FILE_RELATIVE_PATH = "CamelFileRelativePath";
    /**
     * The path of the directory that holds the file, from the root of the share.
     */
    @Metadata(description = "The path of the directory that holds the file, from the root of the share.",
              javaType = "String")
    public static final String FILE_PARENT = Exchange.FILE_PARENT;
    /**
     * The path of the written file from the root of the share (the endpoint directory and the file name). Set by the
     * producer after it writes the file.
     */
    @Metadata(label = "producer",
              description = "The path of the written file from the root of the share (the endpoint directory and the file"
                            + " name). Set by the producer after it writes the file.",
              javaType = "String")
    public static final String FILE_NAME_PRODUCED = Exchange.FILE_NAME_PRODUCED;
    /**
     * The name of the file to write, a {@code String} or an {@code Expression}, that overrules the {@code
     * CamelFileName} header: the producer puts it in {@code CamelFileName}, and removes this header after writing the
     * file, so it applies only once. When the fileName option is set, that is used instead, unless the value is an
     * {@code Expression}.
     */
    @Metadata(label = "producer",
              description = "The name of the file to write, a `String` or an `Expression`, that overrules the"
                            + " `CamelFileName` header: the producer puts it in `CamelFileName`, and removes this header after"
                            + " writing the file, so it applies only once. When the fileName option is set, that is used"
                            + " instead, unless the value is an `Expression`.",
              javaType = "Object")
    public static final String OVERRULE_FILE_NAME = Exchange.OVERRULE_FILE_NAME;

    /**
     * The hostname of the SMB server.
     */
    @Metadata(label = "consumer", description = "The hostname of the SMB server.", javaType = "String")
    public static final String FILE_HOST = "CamelFileHost";
    /**
     * The InputStream of the remote file, with streamDownload. Camel closes it, and the file on the share, when the
     * exchange completes.
     */
    @Metadata(label = "consumer",
              description = "The InputStream of the remote file, with streamDownload. Camel closes it, and the file on"
                            + " the share, when the exchange completes.",
              javaType = "java.io.InputStream")
    public static final String SMB_FILE_INPUT_STREAM = SmbComponent.SMB_FILE_INPUT_STREAM;
    /**
     * The path of the local work file that the consumer downloaded the remote file into, with the localWorkDirectory
     * option. Camel deletes this file when the exchange completes.
     */
    @Metadata(description = "The path of the local work file that the consumer downloaded the remote file into, with the"
                            + " localWorkDirectory option. Camel deletes this file when the exchange completes.",
              javaType = "String")
    public static final String FILE_LOCAL_WORK_PATH = Exchange.FILE_LOCAL_WORK_PATH;
    // for backwards compatibility with existing 'file-exists' that uses a header
    /**
     * Deprecated: use the fileExist option. What the producer does when the file already exists, as a {@code
     * GenericFileExist} value (Override, Append, Fail, Ignore or Move). It takes precedence over the fileExist option.
     */
    @Metadata(label = "producer",
              description = "Deprecated: use the fileExist option. What the producer does when the file already exists,"
                            + " as a `GenericFileExist` value (Override, Append, Fail, Ignore or Move). It takes precedence"
                            + " over the fileExist option.",
              javaType = "org.apache.camel.component.file.GenericFileExist")
    @Deprecated
    public static final String SMB_FILE_EXISTS = "CamelSmbFileExists";
    /**
     * The UNC path of the retrieved file: the server, the share and the path of the file. Set when the consumer
     * downloads the file.
     */
    @Metadata(label = "consumer",
              description = "The UNC path of the retrieved file: the server, the share and the path of the file. Set when"
                            + " the consumer downloads the file.",
              javaType = "String")
    public static final String SMB_UNC_PATH = "CamelSmbUncPath";
}
