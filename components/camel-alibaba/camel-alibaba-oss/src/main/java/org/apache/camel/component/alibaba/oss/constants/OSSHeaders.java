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
package org.apache.camel.component.alibaba.oss.constants;

import org.apache.camel.Exchange;
import org.apache.camel.spi.Metadata;

/**
 * Constants for the message headers of the consumer and the producer
 */
public final class OSSHeaders {
    /**
     * The operation that the producer performs. An exchange property of the same name replaces the operation option,
     * and this header replaces both.
     */
    @Metadata(label = "producer", description = "The operation that the producer performs. An exchange property of the same"
                                                + " name replaces the operation option, and this header replaces both.",
              javaType = "String", enums = "listBuckets,listObjects,putObject,getObject,deleteObject,copyObject,headObject")
    public static final String OPERATION = OSSProperties.OPERATION;
    /**
     * The name of the bucket for the producer, or of the destination bucket for copyObject. An exchange property of the
     * same name replaces the bucketName option, and this header replaces both.
     */
    @Metadata(label = "producer", description = "The name of the bucket for the producer, or of the destination bucket for"
                                                + " copyObject. An exchange property of the same name replaces the bucketName"
                                                + " option, and this header replaces both.",
              javaType = "String")
    public static final String BUCKET_NAME = "CamelAlibabaOssBucketName";
    /**
     * The name of the object, or of the destination object for copyObject. An exchange property of the same name
     * replaces the objectName option, and this header replaces both.
     */
    @Metadata(label = "producer", description = "The name of the object, or of the destination object for copyObject. An"
                                                + " exchange property of the same name replaces the objectName option, and this"
                                                + " header replaces both.",
              javaType = "String")
    public static final String OBJECT_NAME = OSSProperties.OBJECT_NAME;
    /**
     * The name of the source bucket for copyObject, which requires it. If this header is not set, the producer uses an
     * exchange property of the same name.
     */
    @Metadata(label = "producer", description = "The name of the source bucket for copyObject, which requires it. If this"
                                                + " header is not set, the producer uses an exchange property of the same"
                                                + " name.",
              javaType = "String")
    public static final String SOURCE_BUCKET_NAME = OSSProperties.SOURCE_BUCKET_NAME;
    /**
     * The name of the source object for copyObject, which requires it. If this header is not set, the producer uses an
     * exchange property of the same name.
     */
    @Metadata(label = "producer", description = "The name of the source object for copyObject, which requires it. If this"
                                                + " header is not set, the producer uses an exchange property of the same"
                                                + " name.",
              javaType = "String")
    public static final String SOURCE_OBJECT_NAME = OSSProperties.SOURCE_OBJECT_NAME;
    /**
     * The prefix of the names of the objects that listObjects returns. An exchange property of the same name replaces
     * the prefix option for the producer, and this header replaces both.
     */
    @Metadata(label = "producer", description = "The prefix of the names of the objects that listObjects returns. An exchange"
                                                + " property of the same name replaces the prefix option for the producer, and"
                                                + " this header replaces both.",
              javaType = "String")
    public static final String PREFIX = OSSProperties.PREFIX;
    /**
     * The maximum number of objects that listObjects returns. The producer asks for at most 999 objects per request. An
     * exchange property of the same name replaces the maxKeys option, and this header replaces both.
     */
    @Metadata(label = "producer", description = "The maximum number of objects that listObjects returns. The producer asks for"
                                                + " at most 999 objects per request. An exchange property of the same name"
                                                + " replaces the maxKeys option, and this header replaces both.",
              javaType = "Integer")
    public static final String MAX_KEYS = OSSProperties.MAX_KEYS;
    /**
     * The continuation token from which listObjects starts. The CamelAlibabaOssNextContinuationToken header of an
     * earlier listObjects holds it. If this header is not set, the producer uses an exchange property of the same name.
     */
    @Metadata(label = "producer", description = "The continuation token from which listObjects starts. The"
                                                + " CamelAlibabaOssNextContinuationToken header of an earlier listObjects holds"
                                                + " it. If this header is not set, the producer uses an exchange property of"
                                                + " the same name.",
              javaType = "String")
    public static final String CONTINUATION_TOKEN = OSSProperties.CONTINUATION_TOKEN;
    /**
     * The continuation token for the next objects, to set as the CamelAlibabaOssContinuationToken header of the next
     * listObjects. The producer sets it for listObjects when more objects match, and removes it otherwise.
     */
    @Metadata(label = "producer", description = "The continuation token for the next objects, to set as the"
                                                + " CamelAlibabaOssContinuationToken header of the next listObjects. The"
                                                + " producer sets it for listObjects when more objects match, and removes it"
                                                + " otherwise.",
              javaType = "String")
    public static final String NEXT_CONTINUATION_TOKEN = "CamelAlibabaOssNextContinuationToken";
    /**
     * The name of the bucket of the object. The consumer sets it for a consumed object, and the producer for getObject.
     * The producer does not read it.
     */
    @Metadata(label = "common", description = "The name of the bucket of the object. The consumer sets it for a consumed"
                                              + " object, and the producer for getObject. The producer does not read it.",
              javaType = "String")
    public static final String OBJECT_BUCKET = "CamelAlibabaOssObjectBucket";
    /**
     * The key that the object is stored under. The consumer sets it for a consumed object, and the producer for
     * getObject. The producer does not read it.
     */
    @Metadata(label = "common", description = "The key that the object is stored under. The consumer sets it for a consumed"
                                              + " object, and the producer for getObject. The producer does not read it.",
              javaType = "String")
    public static final String OBJECT_KEY = "CamelAlibabaOssObjectKey";
    /**
     * The date and time that the object was last modified. The consumer sets it for a consumed object, and the producer
     * for getObject. The consumer and getObject set it to null when they get no time that they can read.
     */
    @Metadata(label = "common", description = "The date and time that the object was last modified. The consumer sets it for a"
                                              + " consumed object, and the producer for getObject. The consumer and getObject"
                                              + " set it to null when they get no time that they can read.",
              javaType = "java.util.Date")
    public static final String LAST_MODIFIED = "CamelAlibabaOssLastModified";
    /**
     * The entity tag (ETag) of the object, which identifies its content. It is the MD5 hash of the content only for an
     * object created by PutObject. The consumer sets it for a consumed object, and the producer for getObject.
     */
    @Metadata(label = "common", description = "The entity tag (ETag) of the object, which identifies its content. It is the MD5"
                                              + " hash of the content only for an object created by PutObject. The consumer"
                                              + " sets it for a consumed object, and the producer for getObject.",
              javaType = "String")
    public static final String ETAG = "CamelAlibabaOssETag";
    /**
     * The 128-bit Base64-encoded digest of the object. The consumer sets it for a consumed object, and the producer for
     * getObject.
     */
    @Metadata(label = "common", description = "The 128-bit Base64-encoded digest of the object. The consumer sets it for a"
                                              + " consumed object, and the producer for getObject.",
              javaType = "String")
    public static final String CONTENT_MD5 = "CamelAlibabaOssContentMD5";
    /**
     * The value is {@code folder} for an object whose key ends with a slash, and {@code file} for each other object.
     * The consumer sets it for a consumed object, and the producer for getObject.
     */
    @Metadata(label = "common", description = "The value is `folder` for an object whose key ends with a slash, and `file` for"
                                              + " each other object. The consumer sets it for a consumed object, and the"
                                              + " producer for getObject.",
              javaType = "String")
    public static final String OBJECT_TYPE = "CamelAlibabaOssObjectType";
    /**
     * The content length of the object in bytes, as the service reports it. The consumer sets it for a consumed object,
     * and the producer for getObject. The consumer and getObject set it to null when the service reports no content
     * length.
     */
    @Metadata(label = "common", description = "The content length of the object in bytes, as the service reports it. The"
                                              + " consumer sets it for a consumed object, and the producer for getObject. The"
                                              + " consumer and getObject set it to null when the service reports no content"
                                              + " length.",
              javaType = "Long")
    public static final String CONTENT_LENGTH = "CamelAlibabaOssContentLength";
    /**
     * The content type of the object. The consumer sets it for a consumed object, and the producer for getObject.
     * putObject stores it as the content type of the object. When it is not set, the SDK client derives the content
     * type from the extension of the object name by default.
     */
    @Metadata(label = "common", description = "The content type of the object. The consumer sets it for a consumed"
                                              + " object, and the producer for getObject. putObject stores it as the"
                                              + " content type of the object. When it is not set, the SDK client"
                                              + " derives the content type from the extension of the object name by"
                                              + " default.",
              javaType = "String")
    public static final String CONTENT_TYPE = "CamelAlibabaOssContentType";
    /**
     * The content encoding of the object, for example gzip. The consumer sets it for a consumed object, and the
     * producer for getObject. putObject stores it with the object.
     */
    @Metadata(label = "common", description = "The content encoding of the object, for example gzip. The consumer"
                                              + " sets it for a consumed object, and the producer for getObject."
                                              + " putObject stores it with the object.",
              javaType = "String")
    public static final String CONTENT_ENCODING = "CamelAlibabaOssContentEncoding";
    /**
     * The content disposition of the object, for example attachment. The consumer sets it for a consumed object, and
     * the producer for getObject. putObject stores it with the object.
     */
    @Metadata(label = "common", description = "The content disposition of the object, for example attachment. The"
                                              + " consumer sets it for a consumed object, and the producer for"
                                              + " getObject. putObject stores it with the object.",
              javaType = "String")
    public static final String CONTENT_DISPOSITION = "CamelAlibabaOssContentDisposition";
    /**
     * The cache control of the object, for example no-cache. The consumer sets it for a consumed object, and the
     * producer for getObject. putObject stores it with the object.
     */
    @Metadata(label = "common", description = "The cache control of the object, for example no-cache. The consumer"
                                              + " sets it for a consumed object, and the producer for getObject."
                                              + " putObject stores it with the object.",
              javaType = "String")
    public static final String CACHE_CONTROL = "CamelAlibabaOssCacheControl";
    /**
     * The user metadata of the object, as a Map of names and text values. A name has no x-oss-meta- prefix. The
     * consumer sets it for a consumed object, and the producer for getObject. putObject stores it with the object.
     */
    @Metadata(label = "common", description = "The user metadata of the object, as a Map of names and text values. A"
                                              + " name has no x-oss-meta- prefix. The consumer sets it for a consumed"
                                              + " object, and the producer for getObject. putObject stores it with the"
                                              + " object.",
              javaType = "Map<String, String>")
    public static final String METADATA = "CamelAlibabaOssMetadata";
    /**
     * The name of the object. The consumer sets it for a consumed object, and the producer for getObject. Without an
     * object name, putObject can take the folders of a file of the file component from it.
     */
    @Metadata(label = "common", description = "The name of the object. The consumer sets it for a consumed object, and the"
                                              + " producer for getObject. Without an object name, putObject can take"
                                              + " the folders of a file of the file component from it.",
              javaType = "String")
    public static final String FILE_NAME = Exchange.FILE_NAME;

    private OSSHeaders() {
    }
}
