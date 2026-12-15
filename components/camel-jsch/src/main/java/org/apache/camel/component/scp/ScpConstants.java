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
package org.apache.camel.component.scp;

import org.apache.camel.Exchange;
import org.apache.camel.component.file.FileConstants;
import org.apache.camel.spi.Metadata;

/**
 * The message headers of the SCP component.
 */
public final class ScpConstants {

    /**
     * The name of the file to write, relative to the directory of the endpoint, as a String or an Expression. The
     * fileName option is used instead when it is set, unless the header is an Expression. Without either, the producer
     * uses a name generated from the message ID.
     */
    @Metadata(label = "producer",
              description = "The name of the file to write, relative to the directory of the endpoint, as a String or"
                            + " an Expression. The fileName option is used instead when it is set, unless the header is an"
                            + " Expression. Without either, the producer uses a name generated from the message ID.",
              javaType = "String", important = true)
    public static final String FILE_NAME = Exchange.FILE_NAME;
    /**
     * A name that the producer uses instead of the CamelFileName header, as a String or an Expression, only once: the
     * producer removes this header after writing the file. The fileName option still takes precedence over a String.
     */
    @Metadata(label = "producer",
              description = "A name that the producer uses instead of the CamelFileName header, as a String or an"
                            + " Expression, only once: the producer removes this header after writing the file. The"
                            + " fileName option still takes precedence over a String.",
              javaType = "Object")
    public static final String OVERRULE_FILE_NAME = Exchange.OVERRULE_FILE_NAME;
    /**
     * The path and name of the file that the producer wrote: the directory of the endpoint followed by the file name.
     */
    @Metadata(label = "producer",
              description = "The path and name of the file that the producer wrote: the directory of the endpoint"
                            + " followed by the file name.",
              javaType = "String")
    public static final String FILE_NAME_PRODUCED = Exchange.FILE_NAME_PRODUCED;
    /**
     * The checksum of the file that the producer wrote, as a hexadecimal String, computed with the algorithm of the
     * checksumFileAlgorithm option. Only set when that option is set.
     */
    @Metadata(label = "producer",
              description = "The checksum of the file that the producer wrote, as a hexadecimal String, computed with"
                            + " the algorithm of the checksumFileAlgorithm option. Only set when that option is set.",
              javaType = "String")
    public static final String FILE_CHECKSUM = FileConstants.FILE_CHECKSUM;

    private ScpConstants() {
    }
}
