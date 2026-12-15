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
package org.apache.camel.component.mongodb.gridfs;

import org.apache.camel.Exchange;
import org.apache.camel.spi.Metadata;

public final class GridFsConstants {

    /**
     * (producer) The content type that findOne read from the metadata of the file. (consumer) The content type of the
     * file.
     */
    @Metadata(description = "(producer) The content type that findOne read from the metadata of the file."
                            + " (consumer) The content type of the file.",
              javaType = "String")
    public static final String FILE_CONTENT_TYPE = Exchange.FILE_CONTENT_TYPE;
    /**
     * (producer) The size of the file that findOne found. (consumer) The size of the file.
     */
    @Metadata(description = "(producer) The size of the file that findOne found. (consumer) The size of the file.",
              javaType = "long")
    public static final String FILE_LENGTH = Exchange.FILE_LENGTH;
    /**
     * (producer) The upload date of the file that findOne found. (consumer) The upload date of the file.
     */
    @Metadata(description = "(producer) The upload date of the file that findOne found. (consumer) The upload date of"
                            + " the file.",
              javaType = "Date")
    public static final String FILE_LAST_MODIFIED = Exchange.FILE_LAST_MODIFIED;
    /**
     * (producer) The name of the file: the name that create gives the file, and the file that findOne, remove, listAll
     * and count look for. (consumer) The name of the file that was found.
     */
    @Metadata(description = "(producer) The name of the file: the name that create gives the file, and the file that"
                            + " findOne, remove, listAll and count look for. (consumer) The name of the file that was found.",
              javaType = "String")
    public static final String FILE_NAME = Exchange.FILE_NAME;
    /**
     * The content type to store in the metadata of the file that create uploads. It replaces the contentType field of
     * the CamelGridFsMetadata header.
     */
    @Metadata(label = "producer",
              description = "The content type to store in the metadata of the file that create uploads. It replaces the"
                            + " contentType field of the CamelGridFsMetadata header.",
              javaType = "String")
    public static final String CONTENT_TYPE = Exchange.CONTENT_TYPE;
    /**
     * The name of the file that create uploaded, from the CamelFileName header.
     */
    @Metadata(label = "producer",
              description = "The name of the file that create uploaded, from the CamelFileName header.",
              javaType = "String")
    public static final String FILE_NAME_PRODUCED = Exchange.FILE_NAME_PRODUCED;

    public static final String GRIDFS_FILE_ATTRIBUTE_DONE = "done";
    public static final String GRIDFS_FILE_ATTRIBUTE_PROCESSING = "processing";
    public static final String GRIDFS_FILE_KEY_CONTENT_TYPE = "contentType";
    public static final String GRIDFS_FILE_KEY_FILENAME = "filename";
    public static final String GRIDFS_FILE_KEY_UPLOAD_DATE = "uploadDate";
    public static final String PERSISTENT_TIMESTAMP_KEY = "timestamp";
    /**
     * (producer) The metadata to store with the file that create uploads, as a JSON document, and the metadata of the
     * file that findOne found. (consumer) The metadata of the file as a JSON document.
     */
    @Metadata(description = "(producer) The metadata to store with the file that create uploads, as a JSON document, and"
                            + " the metadata of the file that findOne found. (consumer) The metadata of the file as a JSON"
                            + " document.",
              javaType = "String")
    public static final String GRIDFS_METADATA = "CamelGridFsMetadata";
    /**
     * The operation that the producer performs when the operation option is not set: create, remove, findOne, listAll
     * or count.
     */
    @Metadata(label = "producer",
              description = "The operation that the producer performs when the operation option is not set: create,"
                            + " remove, findOne, listAll or count.",
              javaType = "String")
    public static final String GRIDFS_OPERATION = "CamelGridFsOperation";
    /**
     * The size in bytes of the chunks of the file that create uploads. If not set, or not greater than 0, the chunk
     * size of the bucket is used, which is 255 KiB by default.
     */
    @Metadata(label = "producer",
              description = "The size in bytes of the chunks of the file that create uploads. If not set, or not greater"
                            + " than 0, the chunk size of the bucket is used, which is 255 KiB by default.",
              javaType = "Integer")
    public static final String GRIDFS_CHUNKSIZE = "CamelGridFsChunkSize";
    /**
     * The ObjectId of the file that create uploaded.
     */
    @Metadata(label = "producer", description = "The ObjectId of the file that create uploaded.",
              javaType = "org.bson.types.ObjectId")
    public static final String GRIDFS_FILE_ID_PRODUCED = "CamelGridFsFileId";
    /**
     * The ObjectId of the file. create sets it to the id of the file it uploaded, and remove deletes the file with this
     * id. If it is not set, remove deletes the first file it finds with the name in the CamelFileName header.
     */
    @Metadata(label = "producer",
              description = "The ObjectId of the file. create sets it to the id of the file it uploaded, and remove deletes"
                            + " the file with this id. If it is not set, remove deletes the first file it finds with the name"
                            + " in the CamelFileName header.",
              javaType = "org.bson.types.ObjectId")
    public static final String GRIDFS_OBJECT_ID = "CamelGridFsObjectId";

    private GridFsConstants() {
    }
}
