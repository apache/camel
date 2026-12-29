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
package org.apache.camel.component.ibm.cos;

import org.apache.camel.spi.Metadata;

/**
 * Constants used in Camel IBM COS module
 */
public interface IBMCOSConstants {

    /**
     * The name of the bucket the consumed object is contained in
     */
    @Metadata(label = "consumer", description = "The name of the bucket the consumed object is contained in",
              javaType = "String")
    String BUCKET_NAME = "CamelIBMCOSBucketName";
    /**
     * The bucket to copy the object to with the copyObject operation
     */
    @Metadata(label = "producer",
              description = "The bucket to copy the object to with the copyObject operation",
              javaType = "String")
    String BUCKET_DESTINATION_NAME = "CamelIBMCOSBucketDestinationName";
    /**
     * The Cache-Control of the consumed object, which specifies its caching behavior
     */
    @Metadata(description = "The Cache-Control of the consumed object, which specifies its caching behavior",
              javaType = "String")
    String CACHE_CONTROL = "CamelIBMCOSCacheControl";
    /**
     * The Content-Disposition of the consumed object, such as the recommended file name
     */
    @Metadata(description = "The Content-Disposition of the consumed object, such as the recommended file name",
              javaType = "String")
    String CONTENT_DISPOSITION = "CamelIBMCOSContentDisposition";
    /**
     * The Content-Encoding of the consumed object: the content encodings applied to it
     */
    @Metadata(description = "The Content-Encoding of the consumed object: the content encodings applied to it",
              javaType = "String")
    String CONTENT_ENCODING = "CamelIBMCOSContentEncoding";
    /**
     * The Content-Length HTTP header indicating the size of the associated object in bytes. The putObject operation
     * uses it only for a stream body of unknown length, and takes the length from the body otherwise.
     */
    @Metadata(description = "The Content-Length HTTP header indicating the size of the associated object in bytes."
                            + " The putObject operation uses it only for a stream body of unknown length, and takes the length from the body otherwise.",
              javaType = "Long")
    String CONTENT_LENGTH = "CamelIBMCOSContentLength";
    /**
     * The base64 encoded 128-bit MD5 digest of the object. Not used: the component does not set or read this header
     */
    @Metadata(description = "The base64 encoded 128-bit MD5 digest of the object. Not used: the component does not set or read this header",
              javaType = "String")
    String CONTENT_MD5 = "CamelIBMCOSContentMD5";
    /**
     * The Content-Type of the object. The consumer and getObject set it, and putObject stores it with the object
     */
    @Metadata(description = "The Content-Type of the object. The consumer and getObject set it, and putObject stores it with the object",
              javaType = "String")
    String CONTENT_TYPE = "CamelIBMCOSContentType";
    /**
     * The ETag of the object. Set by the consumer, getObject and putObject
     */
    @Metadata(description = "The ETag of the object. Set by the consumer, getObject and putObject",
              javaType = "String")
    String E_TAG = "CamelIBMCOSETag";
    /**
     * The key of the object. The consumer sets it, and the producer uses it instead of the keyName option
     */
    @Metadata(description = "The key of the object. The consumer sets it, and the producer uses it instead of the keyName option",
              javaType = "String")
    String KEY = "CamelIBMCOSKey";
    /**
     * The key to copy the object to with the copyObject operation
     */
    @Metadata(label = "producer", description = "The key to copy the object to with the copyObject operation",
              javaType = "String")
    String DESTINATION_KEY = "CamelIBMCOSDestinationKey";
    /**
     * The date and time at which the object was last modified. Set by the consumer and getObject
     */
    @Metadata(description = "The date and time at which the object was last modified. Set by the consumer and getObject",
              javaType = "java.util.Date")
    String LAST_MODIFIED = "CamelIBMCOSLastModified";
    /**
     * The version ID of the object, when versioning is enabled on the bucket. Set by the consumer and putObject
     */
    @Metadata(description = "The version ID of the object, when versioning is enabled on the bucket. Set by the consumer and putObject",
              javaType = "String")
    String VERSION_ID = "CamelIBMCOSVersionId";
    /**
     * The operation to perform, instead of the operation option
     */
    @Metadata(description = "The operation to perform, instead of the operation option",
              javaType = "org.apache.camel.component.ibm.cos.IBMCOSOperations")
    String COS_OPERATION = "CamelIBMCOSOperation";
    /**
     * Only list the objects whose key starts with this prefix, with the listObjects operation. The consumer uses the
     * prefix option instead
     */
    @Metadata(description = "Only list the objects whose key starts with this prefix, with the listObjects operation. The consumer uses the prefix option instead",
              javaType = "String")
    String PREFIX = "CamelIBMCOSPrefix";
    /**
     * The delimiter, such as /, that groups keys with the listObjects operation: the objects whose key contains it
     * after the prefix are rolled up into common prefixes and are not listed. The consumer uses the delimiter option
     * instead
     */
    @Metadata(description = "The delimiter, such as /, that groups keys with the listObjects operation: the objects whose key contains it after the prefix are rolled up into common prefixes and are not listed. The consumer uses the delimiter option instead",
              javaType = "String")
    String DELIMITER = "CamelIBMCOSDelimiter";
    /**
     * The list of keys of the objects to delete with the deleteObjects operation
     */
    @Metadata(label = "producer", description = "The list of keys of the objects to delete with the deleteObjects operation",
              javaType = "java.util.List<String>")
    String KEYS_TO_DELETE = "CamelIBMCOSKeysToDelete";
    /**
     * The user metadata of the object, as a map. The consumer sets it, and putObject stores it with the object
     */
    @Metadata(description = "The user metadata of the object, as a map. The consumer sets it, and putObject stores it with the object",
              javaType = "java.util.Map<String, String>")
    String METADATA = "CamelIBMCOSMetadata";
    /**
     * The position of the first byte to get with the getObjectRange operation, counted from 0
     */
    @Metadata(label = "producer",
              description = "The position of the first byte to get with the getObjectRange operation, counted from 0",
              javaType = "Long")
    String RANGE_START = "CamelIBMCOSRangeStart";
    /**
     * The position of the last byte to get with the getObjectRange operation, inclusive
     */
    @Metadata(label = "producer",
              description = "The position of the last byte to get with the getObjectRange operation, inclusive",
              javaType = "Long")
    String RANGE_END = "CamelIBMCOSRangeEnd";
    /**
     * Whether the bucket exists, set by the headBucket operation. Also true when the bucket exists but access to it is
     * denied
     */
    @Metadata(label = "producer",
              description = "Whether the bucket exists, set by the headBucket operation. Also true when the bucket exists but access to it is denied",
              javaType = "Boolean")
    String BUCKET_EXISTS = "CamelIBMCOSBucketExists";
    /**
     * The bucket name to use instead of the bucket of the endpoint, in which this object will be stored or which will
     * be used for the current operation
     */
    @Metadata(label = "producer",
              description = "The bucket name to use instead of the bucket of the endpoint, in which this object will be stored or which will be used for the current operation",
              javaType = "String")
    String OVERRIDE_BUCKET_NAME = "CamelIBMCOSOverrideBucketName";
}
