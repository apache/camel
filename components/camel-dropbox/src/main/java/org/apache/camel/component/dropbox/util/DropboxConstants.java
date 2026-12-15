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
package org.apache.camel.component.dropbox.util;

import org.apache.camel.Exchange;
import org.apache.camel.spi.Metadata;

public interface DropboxConstants {

    String DROPBOX_FILE_SEPARATOR = "/";
    long POLL_CONSUMER_DELAY = 60 * 60 * 1000L;

    /**
     * The path on Dropbox, starting with /, to use instead of the remotePath option.
     */
    @Metadata(label = "all", description = "The path on Dropbox, starting with /, to use instead of the remotePath option.",
              javaType = "String")
    String HEADER_REMOTE_PATH = "CamelDropboxRemotePath";
    /**
     * The path on Dropbox to move to, used instead of the newRemotePath option.
     */
    @Metadata(label = "move", description = "The path on Dropbox to move to, used instead of the newRemotePath option.",
              javaType = "String")
    String HEADER_NEW_REMOTE_PATH = "CamelDropboxNewRemotePath";
    /**
     * The file or folder on the local file system to upload, used instead of the localPath option. It is used only when
     * the allowLocalPathFromHeader option is true; otherwise a put with this header fails.
     */
    @Metadata(label = "put",
              description = "The file or folder on the local file system to upload, used instead of the localPath option."
                            + " It is used only when the allowLocalPathFromHeader option is true; otherwise a put with"
                            + " this header fails.",
              javaType = "String")
    String HEADER_LOCAL_PATH = "CamelDropboxLocalPath";
    /**
     * The upload mode, add or force, used instead of the uploadMode option.
     */
    @Metadata(label = "put", description = "The upload mode, add or force, used instead of the uploadMode option.",
              javaType = "String")
    String HEADER_UPLOAD_MODE = "CamelDropboxUploadMode";
    /**
     * The text to search for, used instead of the query option.
     */
    @Metadata(label = "search", description = "The text to search for, used instead of the query option.", javaType = "String")
    String HEADER_QUERY = "CamelDropboxQuery";
    /**
     * The file name that put appends to a remote path that ends with / and does not exist yet, when it uploads the
     * message body. When not set, the CamelFileName header is used, else the message id.
     */
    @Metadata(label = "put",
              description = "The file name that put appends to a remote path that ends with / and does not exist yet, when it uploads the message body. When not set, the CamelFileName header is used, else the message id.",
              javaType = "String")
    String HEADER_PUT_FILE_NAME = "CamelDropboxPutFileName";
    /**
     * The file name that put appends to a remote path that ends with / and does not exist yet, when it uploads the
     * message body and the CamelDropboxPutFileName header is not set. When neither is set, the message id is used.
     */
    @Metadata(label = "put",
              description = "The file name that put appends to a remote path that ends with / and does not exist yet, when it uploads the message body and the CamelDropboxPutFileName header is not set. When neither is set, the message id is used.",
              javaType = "String")
    String FILE_NAME = Exchange.FILE_NAME;
    /**
     * The Dropbox path of the downloaded file, when get returns exactly one file (the body is then its content).
     */
    @Metadata(label = "get",
              description = "The Dropbox path of the downloaded file, when get returns exactly one file (the body is then its content).",
              javaType = "String")
    String DOWNLOADED_FILE = DropboxResultHeader.DOWNLOADED_FILE.name();
    /**
     * The Dropbox paths of the downloaded files, one per line, when get returns no file or more than one file (the body
     * is then a Map of path to content).
     */
    @Metadata(label = "get",
              description = "The Dropbox paths of the downloaded files, one per line, when get returns no file or more than one file (the body is then a Map of path to content).",
              javaType = "String")
    String DOWNLOADED_FILES = DropboxResultHeader.DOWNLOADED_FILES.name();
    /**
     * The Dropbox path of the uploaded file, when put uploads exactly one file (the body is then its result, OK or KO).
     */
    @Metadata(label = "put",
              description = "The Dropbox path of the uploaded file, when put uploads exactly one file (the body is then its result, OK or KO).",
              javaType = "String")
    String UPLOADED_FILE = DropboxResultHeader.UPLOADED_FILE.name();
    /**
     * The Dropbox paths of the uploaded files, one per line, when put uploads a folder with more than one file (the
     * body is then a Map of path to result).
     */
    @Metadata(label = "put",
              description = "The Dropbox paths of the uploaded files, one per line, when put uploads a folder with more than one file (the body is then a Map of path to result).",
              javaType = "String")
    String UPLOADED_FILES = DropboxResultHeader.UPLOADED_FILES.name();
    /**
     * The files and folders found, one per line as the name, a dash and the Dropbox path.
     */
    @Metadata(label = "search",
              description = "The files and folders found, one per line as the name, a dash and the Dropbox path.",
              javaType = "String")
    String FOUND_FILES = DropboxResultHeader.FOUND_FILES.name();
    /**
     * The Dropbox path that was deleted.
     */
    @Metadata(label = "del", description = "The Dropbox path that was deleted.", javaType = "String")
    String DELETED_PATH = DropboxResultHeader.DELETED_PATH.name();
    /**
     * The Dropbox path that was moved from; the body holds the new path.
     */
    @Metadata(label = "move", description = "The Dropbox path that was moved from; the body holds the new path.",
              javaType = "String")
    String MOVED_PATH = DropboxResultHeader.MOVED_PATH.name();
}
