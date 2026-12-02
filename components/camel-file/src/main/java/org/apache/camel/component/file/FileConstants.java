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
package org.apache.camel.component.file;

import org.apache.camel.Exchange;
import org.apache.camel.spi.Metadata;

public final class FileConstants {

    @Metadata(label = "consumer", description = "The size of the file in bytes.", javaType = "long", important = true)
    public static final String FILE_LENGTH = Exchange.FILE_LENGTH;
    @Metadata(label = "consumer",
              description = "The last modified time of the file, in milliseconds since the epoch (1970-01-01T00:00:00Z)."
                            + " With the keepLastModified option, the producer sets this time (a `Long` or a"
                            + " `java.util.Date`) on the file it writes.",
              javaType = "long")
    public static final String FILE_LAST_MODIFIED = Exchange.FILE_LAST_MODIFIED;
    @Metadata(label = "consumer",
              description = "The last modified time of the consumed file, in milliseconds since the epoch: the same value as"
                            + " `CamelFileLastModified`. Only set when the last modified time is known.",
              javaType = "long")
    public static final String MESSAGE_TIMESTAMP = Exchange.MESSAGE_TIMESTAMP;
    @Metadata(label = "producer",
              description = "The path of the local work file, which a remote file consumer (such as FTP) sets when it uses"
                            + " the localWorkDirectory option. When the message body is a file, the file producer moves"
                            + " this local work file to the target instead of copying the body.",
              javaType = "String")
    public static final String FILE_LOCAL_WORK_PATH = Exchange.FILE_LOCAL_WORK_PATH;
    @Metadata(label = "consumer", description = "Only the file name (the name with no leading paths).", javaType = "String")
    public static final String FILE_NAME_ONLY = Exchange.FILE_NAME_ONLY;
    @Metadata(description = "Consumer: the name of the consumed file, relative to the starting directory (with the"
                            + " flatten option, only the file name). Producer: the name of the file to write, relative to"
                            + " the starting directory; it can be a `String`, which is used as is (not evaluated as an"
                            + " expression), or an `Expression`, which is evaluated. The fileName option takes precedence"
                            + " over this header, unless the header is an `Expression`. When neither is set, the producer"
                            + " uses the message ID as the file name.",
              javaType = "String",
              important = true)
    public static final String FILE_NAME = Exchange.FILE_NAME;
    @Metadata(label = "consumer",
              description = "The name of the consumed file, relative to the starting directory. Unlike `CamelFileName`, it"
                            + " keeps this value when the route or the flatten option changes `CamelFileName`.",
              javaType = "String")
    public static final String FILE_NAME_CONSUMED = Exchange.FILE_NAME_CONSUMED;
    @Metadata(label = "consumer",
              description = "Whether the path of the consumed file is absolute, which is the case when the starting"
                            + " directory is an absolute path.",
              javaType = "Boolean")
    public static final String FILE_ABSOLUTE = "CamelFileAbsolute";
    @Metadata(label = "consumer", description = "The absolute path of the consumed file, including its name.",
              javaType = "String")
    public static final String FILE_ABSOLUTE_PATH = "CamelFileAbsolutePath";
    @Metadata(label = "consumer",
              description = "The file attributes read with the extendedAttributes option, as a `Map` keyed by view:name,"
                            + " such as posix:owner.",
              javaType = "Map<String, Object>")
    public static final String FILE_EXTENDED_ATTRIBUTES = "CamelFileExtendedAttributes";
    @Metadata(label = "consumer",
              description = "The content type of the consumed file, as java.nio.file.Files.probeContentType detects it."
                            + " Only set when the probeContentType option is enabled.",
              javaType = "String")
    public static final String FILE_CONTENT_TYPE = Exchange.FILE_CONTENT_TYPE;
    @Metadata(label = "consumer",
              description = "The path of the consumed file, including its name: the absolute path when the starting"
                            + " directory is absolute, otherwise the starting directory followed by the relative path of"
                            + " the file.",
              javaType = "String")
    public static final String FILE_PATH = Exchange.FILE_PATH;
    @Metadata(label = "consumer", description = "The path of the consumed file relative to the starting directory, including"
                                                + " its name.",
              javaType = "String")
    public static final String FILE_RELATIVE_PATH = "CamelFileRelativePath";
    @Metadata(description = "The path of the directory that holds the file. The consumer sets it for the consumed file, and"
                            + " the producer for the existing file when it evaluates the moveExisting option.",
              javaType = "String")
    public static final String FILE_PARENT = Exchange.FILE_PARENT;
    @Metadata(label = "producer",
              description = "The path (directory and name) of the file that the producer wrote. It is absolute when the"
                            + " starting directory is an absolute path.",
              javaType = "String")
    public static final String FILE_NAME_PRODUCED = Exchange.FILE_NAME_PRODUCED;
    @Metadata(label = "producer",
              description = "The name of the file to write, used instead of `CamelFileName` for one write: the producer"
                            + " uses it as `CamelFileName`, then removes it after writing the file and restores the previous"
                            + " `CamelFileName`. It can be a `String` (or a value that converts to a `String`) or an"
                            + " `Expression`. When the fileName option is set, it still takes precedence, unless this"
                            + " header is an `Expression`.",
              javaType = "Object")
    public static final String OVERRULE_FILE_NAME = Exchange.OVERRULE_FILE_NAME;
    @Metadata(label = "consumer",
              description = "The consumed file and the offset to resume reading it from, as an"
                            + " `org.apache.camel.resume.Resumable`. The offset is the one that the resume strategy of the"
                            + " consumer has for the file, and is null when there is none.",
              javaType = "org.apache.camel.resume.Resumable")
    public static final String INITIAL_OFFSET = "CamelFileInitialOffset";
    @Metadata(label = "producer",
              description = "The checksum of the file that the producer wrote, as a hexadecimal string, computed with the"
                            + " algorithm of the checksumFileAlgorithm option. Only set when that option is set.",
              javaType = "String")
    public static final String FILE_CHECKSUM = "CamelFileChecksum";

    /**
     * Sub folder used by camel-file as default sub-folder for moving processing file when they are done.
     */
    public static final String DEFAULT_SUB_FOLDER = ".camel";

    private FileConstants() {
        // Utility class
    }
}
