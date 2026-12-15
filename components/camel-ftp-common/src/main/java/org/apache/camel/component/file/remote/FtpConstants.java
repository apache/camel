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
package org.apache.camel.component.file.remote;

import org.apache.camel.Exchange;
import org.apache.camel.spi.Metadata;

/**
 * Constants
 */
public final class FtpConstants {

    /**
     * A {@code long} value containing the file size.
     */
    @Metadata(label = "consumer", description = "A `long` value containing the file size.", javaType = "long", important = true)
    public static final String FILE_LENGTH = Exchange.FILE_LENGTH;
    /**
     * A {@code Long} value containing the last modified timestamp of the file.
     */
    @Metadata(label = "consumer", description = "A `Long` value containing the last modified timestamp of the file.",
              javaType = "long")
    public static final String FILE_LAST_MODIFIED = Exchange.FILE_LAST_MODIFIED;
    /**
     * Only the file name (the name with no leading paths).
     */
    @Metadata(label = "consumer", description = "Only the file name (the name with no leading paths).", javaType = "String")
    public static final String FILE_NAME_ONLY = Exchange.FILE_NAME_ONLY;
    /**
     * (producer) Specifies the name of the file to write (relative to the endpoint directory). This name can be a
     * {@code String}; a {@code String} with a file or simple Language expression; or an Expression object. If it's
     * {@code null} then Camel will auto-generate a filename based on the message unique ID. (consumer) Name of the
     * consumed file as a relative file path with offset from the starting directory configured on the endpoint.
     */
    @Metadata(description = "(producer) Specifies the name of the file to write (relative to the endpoint"
                            + " directory). This name can be a `String`; a `String` with a"
                            + " file or simple Language expression; or an Expression object. If it's"
                            + " `null` then Camel will auto-generate a filename based on the message"
                            + " unique ID. (consumer) Name of the consumed file as a relative file path with offset from the"
                            + " starting directory configured on the endpoint.",
              javaType = "String", important = true)
    public static final String FILE_NAME = Exchange.FILE_NAME;
    /**
     * The name of the file that has been consumed
     */
    @Metadata(label = "consumer", description = "The name of the file that has been consumed", javaType = "String")
    public static final String FILE_NAME_CONSUMED = Exchange.FILE_NAME_CONSUMED;
    /**
     * Whether the path of the consumed file is absolute ({@code true}), or relative ({@code false}).
     */
    @Metadata(label = "consumer", description = "Whether the path of the consumed file is absolute (`true`), or"
                                                + " relative (`false`).",
              javaType = "Boolean")
    public static final String FILE_ABSOLUTE = "CamelFileAbsolute";
    /**
     * The absolute path to the file. For relative files this path holds the relative path instead.
     */
    @Metadata(label = "consumer", description = "The absolute path to the file. For relative files this path holds the"
                                                + " relative path instead.",
              javaType = "String")
    public static final String FILE_ABSOLUTE_PATH = "CamelFileAbsolutePath";
    /**
     * The file path. For relative files this is the starting directory. For absolute files this is the absolute path.
     */
    @Metadata(label = "consumer", description = "The file path. For relative files this is the starting directory."
                                                + " For absolute files this is the absolute path.",
              javaType = "String")
    public static final String FILE_PATH = Exchange.FILE_PATH;
    /**
     * The relative path.
     */
    @Metadata(label = "consumer", description = "The relative path.", javaType = "String")
    public static final String FILE_RELATIVE_PATH = "CamelFileRelativePath";
    /**
     * The parent path.
     */
    @Metadata(description = "The parent path.", javaType = "String")
    public static final String FILE_PARENT = Exchange.FILE_PARENT;
    /**
     * The path and name of the file that the producer wrote: the starting directory of the endpoint followed by the
     * file name. This header is set by Camel, to provide the name of the file that was written.
     */
    @Metadata(label = "producer", description = "The path and name of the file that the producer wrote: the starting"
                                                + " directory of the endpoint followed by the file name. This header is"
                                                + " set by Camel, to provide the name of the file that was written.",
              javaType = "String")
    public static final String FILE_NAME_PRODUCED = Exchange.FILE_NAME_PRODUCED;
    /**
     * Is used for overruling {@code CamelFileName} header and use the value instead (but only once, as the producer
     * will remove this header after writing the file). The value can only be a String. Notice that if the option {@code
     * fileName} has been configured, then this is still being evaluated.
     */
    @Metadata(label = "producer", description = "Is used for overruling `CamelFileName` header and use the"
                                                + " value instead (but only once, as the producer will remove this header"
                                                + " after writing the file). The value can only be a String. Notice that"
                                                + " if the option `fileName` has been configured, then this is still being"
                                                + " evaluated.",
              javaType = "Object")
    public static final String OVERRULE_FILE_NAME = Exchange.OVERRULE_FILE_NAME;
    /**
     * Path to the local work file, if local work directory is used.
     */
    @Metadata(label = "consumer", description = "Path to the local work file, if local work directory is used.",
              javaType = "String")
    public static final String FILE_LOCAL_WORK_PATH = Exchange.FILE_LOCAL_WORK_PATH;

    /**
     * The input stream of the remote file, when the consumer uses streamDownload=true.
     */
    @Metadata(label = "consumer", description = "The input stream of the remote file, when the consumer uses"
                                                + " streamDownload=true.",
              javaType = "java.io.InputStream")
    public static final String REMOTE_FILE_INPUT_STREAM = RemoteFileComponent.REMOTE_FILE_INPUT_STREAM;
    /**
     * The remote hostname.
     */
    @Metadata(label = "consumer", description = "The remote hostname.", javaType = "String")
    public static final String FILE_HOST = "CamelFileHost";
    /**
     * The reply code of the last operation on the server. For ftp and ftps, it is the reply code of the FTP server. For
     * sftp, it is the SFTP status code, 0 when the operation succeeded. The mina-sftp component does not set it.
     */
    @Metadata(description = "The reply code of the last operation on the server. For ftp and ftps, it is the reply code"
                            + " of the FTP server. For sftp, it is the SFTP status code, 0 when the operation succeeded."
                            + " The mina-sftp component does not set it.",
              javaType = "int", important = true)
    public static final String FTP_REPLY_CODE = "CamelFtpReplyCode";
    /**
     * The reply text of the last operation on the server. For ftp and ftps, it is the reply text of the FTP server. For
     * sftp, it is OK when the operation succeeded, or the error message. The mina-sftp component does not set it.
     */
    @Metadata(description = "The reply text of the last operation on the server. For ftp and ftps, it is the reply"
                            + " text of the FTP server. For sftp, it is OK when the operation succeeded, or the error"
                            + " message. The mina-sftp component does not set it.",
              javaType = "String", important = true)
    public static final String FTP_REPLY_STRING = "CamelFtpReplyString";

    private FtpConstants() {
    }
}
