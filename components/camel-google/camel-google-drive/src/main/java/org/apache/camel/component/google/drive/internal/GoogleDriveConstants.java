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
package org.apache.camel.component.google.drive.internal;

import org.apache.camel.spi.Metadata;

/**
 * Constants for GoogleDrive component.
 */
public final class GoogleDriveConstants {

    // prefix for parameters when passed as exchange header properties
    /**
     * The prefix of the headers that carry the parameters of the API method and of its request: the header
     * CamelGoogleDrive.fileId holds the fileId parameter, and CamelGoogleDrive.alt set to media gives the content of a
     * file with drive-files/get and drive-revisions/get.
     */
    @Metadata(description = "The prefix of the headers that carry the parameters of the API method and of its request:"
                            + " the header CamelGoogleDrive.fileId holds the fileId parameter, and CamelGoogleDrive.alt"
                            + " set to media gives the content of a file with drive-files/get and drive-revisions/get.",
              javaType = "Object")
    public static final String PROPERTY_PREFIX = "CamelGoogleDrive.";

    /**
     * The metadata of the file to upload, which is the content parameter of drive-files/create. Converting the body of
     * a file consumer to com.google.api.services.drive.model.File sets it, with the name of the file.
     */
    @Metadata(label = "producer",
              description = "The metadata of the file to upload, which is the content parameter of drive-files/create."
                            + " Converting the body of a file consumer to"
                            + " com.google.api.services.drive.model.File sets it, with the name of the file.",
              javaType = "com.google.api.services.drive.model.File")
    public static final String CONTENT = PROPERTY_PREFIX + "content";

    /**
     * The content of the file to upload, which is the mediaContent parameter of drive-files/create and
     * drive-files/update. Converting the body of a file consumer to com.google.api.services.drive.model.File sets it,
     * with the content of the file.
     */
    @Metadata(label = "producer",
              description = "The content of the file to upload, which is the mediaContent parameter of drive-files/create"
                            + " and drive-files/update. Converting the body of a file consumer to"
                            + " com.google.api.services.drive.model.File sets it, with the content of the file.",
              javaType = "com.google.api.client.http.AbstractInputStreamContent")
    public static final String MEDIA_CONTENT = PROPERTY_PREFIX + "mediaContent";

    // thread profile name for this component
    public static final String THREAD_PROFILE_NAME = "CamelGoogleDrive";

    /**
     * Prevent instantiation.
     */
    private GoogleDriveConstants() {
    }
}
