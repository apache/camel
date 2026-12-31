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
package org.apache.camel.component.aws2.s3;

import org.apache.camel.Exchange;
import org.apache.camel.spi.Metadata;

/**
 * Constants used in Camel AWS2 S3 module
 */
public interface AWS2S3Constants {

    /**
     * The name of the bucket of the consumed object. The producer does not read this header: use
     * CamelAwsS3OverrideBucketName to use another bucket than the one of the endpoint.
     */
    @Metadata(description = "The name of the bucket of the consumed object. The producer does not read this header: use"
                            + " CamelAwsS3OverrideBucketName to use another bucket than the one of the endpoint.",
              javaType = "String")
    String BUCKET_NAME = "CamelAwsS3BucketName";
    /**
     * The bucket that the producer used for the operation (from the CamelAwsS3OverrideBucketName header or the bucket
     * of the endpoint), set after the operation.
     */
    @Metadata(label = "producer",
              description = "The bucket that the producer used for the operation (from the CamelAwsS3OverrideBucketName"
                            + " header or the bucket of the endpoint), set after the operation.",
              javaType = "String")
    String PRODUCED_BUCKET_NAME = "CamelAwsS3ProducedBucketName";
    /**
     * The bucket that the copyObject operation copies the object to. Required by copyObject.
     */
    @Metadata(label = "producer",
              description = "The bucket that the copyObject operation copies the object to. Required by copyObject.",
              javaType = "String")
    String BUCKET_DESTINATION_NAME = "CamelAwsS3BucketDestinationName";
    /**
     * Whether the bucket exists, set by the headBucket operation: false when S3 answers that there is no such bucket.
     */
    @Metadata(description = "Whether the bucket exists, set by the headBucket operation: false when S3 answers that there"
                            + " is no such bucket.",
              javaType = "boolean")
    String BUCKET_EXISTS = "CamelAwsS3BucketExists";
    /**
     * The *optional* Cache-Control HTTP header which allows the user to specify caching behavior along the HTTP
     * request/reply chain.
     */
    @Metadata(description = """
            The *optional* Cache-Control HTTP header which allows the user to
            specify caching behavior along the HTTP request/reply chain.""",
              javaType = "String")
    String CACHE_CONTROL = "CamelAwsS3ContentControl";
    /**
     * The *optional* Content-Disposition HTTP header, which specifies presentational information such as the
     * recommended filename for the object to be saved as.
     */
    @Metadata(description = """
            The *optional* Content-Disposition HTTP header, which specifies
            presentational information such as the recommended filename for the
            object to be saved as.""",
              javaType = "String")
    String CONTENT_DISPOSITION = "CamelAwsS3ContentDisposition";
    /**
     * The *optional* Content-Encoding HTTP header specifying what content encodings have been applied to the object and
     * what decoding mechanisms must be applied in order to obtain the media-type referenced by the Content-Type field.
     */
    @Metadata(description = """
            The *optional* Content-Encoding HTTP header specifying what content
            encodings have been applied to the object and what decoding mechanisms
            must be applied in order to obtain the media-type referenced by the
            Content-Type field.""",
              javaType = "String")
    String CONTENT_ENCODING = "CamelAwsS3ContentEncoding";
    /**
     * The size of the object in bytes (Content-Length). The consumer and the getObject operation set it. An upload uses
     * it as the length of a body whose length is not known without reading it, such as a stream.
     */
    @Metadata(description = """
            The size of the object in bytes (Content-Length). The consumer and the getObject operation set it. An upload
            uses it as the length of a body whose length is not known without reading it, such as a stream.""",
              javaType = "Long")
    String CONTENT_LENGTH = "CamelAwsS3ContentLength";
    /**
     * The base64-encoded 128-bit MD5 digest of the content to upload (Content-MD5, RFC 1864), which S3 uses to check
     * that it received the content without error. Only a single PutObject upload sends it, not a multipart upload.
     */
    @Metadata(description = """
            The base64-encoded 128-bit MD5 digest of the content to upload (Content-MD5, RFC 1864), which S3 uses to
            check that it received the content without error. Only a single PutObject upload sends it, not a multipart
            upload.""",
              javaType = "String")
    String CONTENT_MD5 = "CamelAwsS3ContentMD5";
    /**
     * The Content-Type HTTP header, which indicates the type of content stored in the associated object. The value of
     * this header is a standard MIME type.
     */
    @Metadata(description = """
            The Content-Type HTTP header, which indicates the type of content stored
            in the associated object. The value of this header is a standard MIME
            type.""",
              javaType = "String")
    String CONTENT_TYPE = "CamelAwsS3ContentType";
    /**
     * The entity tag (ETag) of the object: of the consumed or got object, or of the object that an upload stored. For
     * an object uploaded with a single PutObject and not encrypted with SSE-KMS or SSE-C, it is the hex MD5 digest of
     * its content; for a multipart upload it is not.
     */
    @Metadata(description = """
            The entity tag (ETag) of the object: of the consumed or got object, or of the object that an upload stored.
            For an object uploaded with a single PutObject and not encrypted with SSE-KMS or SSE-C, it is the hex MD5
            digest of its content; for a multipart upload it is not.""",
              javaType = "String")
    String E_TAG = "CamelAwsS3ETag";
    /**
     * The key of the object: of the consumed object, and for the producer the key that the operation uses, instead of
     * the keyName option. The producer uses the value of the header as it is: Simple expressions are only evaluated in
     * the keyName option. Not used in streaming upload mode.
     */
    @Metadata(description = "The key of the object: of the consumed object, and for the producer the key that the operation"
                            + " uses, instead of the keyName option. The producer uses the value of the header as it is:"
                            + " Simple expressions are only evaluated in the keyName option. Not used in streaming upload"
                            + " mode.",
              javaType = "String")
    String KEY = "CamelAwsS3Key";
    /**
     * The key that the producer used for the operation (from the CamelAwsS3Key header or the keyName option), set after
     * the operation.
     */
    @Metadata(label = "producer",
              description = "The key that the producer used for the operation (from the CamelAwsS3Key header or the keyName"
                            + " option), set after the operation.",
              javaType = "String")
    String PRODUCED_KEY = "CamelAwsS3ProducedKey";
    /**
     * The key of the copy that the copyObject operation creates in the destination bucket. Required by copyObject.
     */
    @Metadata(label = "producer",
              description = "The key of the copy that the copyObject operation creates in the destination bucket. Required"
                            + " by copyObject.",
              javaType = "String")
    String DESTINATION_KEY = "CamelAwsS3DestinationKey";
    /**
     * The value of the Last-Modified header, indicating the date and time at which Amazon S3 last recorded a
     * modification to the associated object.
     */
    @Metadata(description = """
            The value of the Last-Modified header, indicating the date and time at
            which Amazon S3 last recorded a modification to the associated object.""",
              javaType = "Date")
    String LAST_MODIFIED = "CamelAwsS3LastModified";
    /**
     * The storage class of the object, set by the consumer and the getObject operation. An upload or copyObject
     * operation uses it instead of the storageClass option.
     */
    @Metadata(description = "The storage class of the object, set by the consumer and the getObject operation. An upload"
                            + " or copyObject operation uses it instead of the storageClass option.",
              javaType = "String")
    String STORAGE_CLASS = "CamelAwsS3StorageClass";
    /**
     * (producer) The *optional* version ID of the newly uploaded object. (consumer) The version ID of the associated
     * Amazon S3 object if available. Version IDs are only assigned to objects when an object is uploaded to an Amazon
     * S3 bucket that has object versioning enabled.
     */
    @Metadata(description = """
            (producer) The *optional* version ID of the newly uploaded object.
            (consumer) The version ID of the associated Amazon S3 object if available. Version
            IDs are only assigned to objects when an object is uploaded to an Amazon
            S3 bucket that has object versioning enabled.""",
              javaType = "String")
    String VERSION_ID = "CamelAwsS3VersionId";
    /**
     * The canned ACL to apply to the uploaded or copied object, and the one that the putObjectAcl operation sets
     * (required there). Accepts either an S3 canned ACL value (such as private, public-read or
     * bucket-owner-full-control) or the name of a constant of {@code
     * software.amazon.awssdk.services.s3.model.ObjectCannedACL} (such as PRIVATE or BUCKET_OWNER_FULL_CONTROL).
     */
    @Metadata(label = "producer", description = """
            The canned ACL to apply to the uploaded or copied object, and the one that the putObjectAcl operation sets
            (required there). Accepts either an S3 canned ACL value (such as private, public-read or
            bucket-owner-full-control) or the name of a constant of
            `software.amazon.awssdk.services.s3.model.ObjectCannedACL` (such as PRIVATE or
            BUCKET_OWNER_FULL_CONTROL).""",
              javaType = "String")
    String CANNED_ACL = "CamelAwsS3CannedAcl";
    /**
     * A canned ACL, as a BucketCannedACL, whose value (such as private or public-read) is applied to the uploaded
     * object. It replaces CamelAwsS3CannedAcl when both are set.
     */
    @Metadata(label = "producer",
              description = "A canned ACL, as a BucketCannedACL, whose value (such as private or public-read) is applied"
                            + " to the uploaded object. It replaces CamelAwsS3CannedAcl when both are set.",
              javaType = "software.amazon.awssdk.services.s3.model.BucketCannedACL")
    String ACL = "CamelAwsS3Acl";
    /**
     * Gives the grantee READ, READ_ACP, and WRITE_ACP permissions on the object. The value is a grantee expression:
     * {@code id=} followed by the canonical user ID, {@code emailAddress=} followed by the email address, or {@code
     * uri=} followed by the URI of the group.
     */
    @Metadata(label = "producer", description = """
            Gives the grantee READ, READ_ACP, and WRITE_ACP permissions on the object. The value is a grantee
            expression: `id=` followed by the canonical user ID, `emailAddress=` followed by the email address, or
            `uri=` followed by the URI of the group.""",
              javaType = "String")
    String GRANT_FULL_CONTROL = "CamelAwsS3GrantFullControl";
    /**
     * Allows the grantee to read the object data and its metadata. The value is a grantee expression: {@code id=}
     * followed by the canonical user ID, {@code emailAddress=} followed by the email address, or {@code uri=} followed
     * by the URI of the group.
     */
    @Metadata(label = "producer", description = """
            Allows the grantee to read the object data and its metadata. The value is a grantee expression:
            `id=` followed by the canonical user ID, `emailAddress=` followed by the email address, or `uri=` followed
            by the URI of the group.""",
              javaType = "String")
    String GRANT_READ = "CamelAwsS3GrantRead";
    /**
     * Allows the grantee to read the object ACL. The value is a grantee expression: {@code id=} followed by the
     * canonical user ID, {@code emailAddress=} followed by the email address, or {@code uri=} followed by the URI of
     * the group.
     */
    @Metadata(label = "producer", description = """
            Allows the grantee to read the object ACL. The value is a grantee expression:
            `id=` followed by the canonical user ID, `emailAddress=` followed by the email address, or `uri=` followed
            by the URI of the group.""",
              javaType = "String")
    String GRANT_READ_ACP = "CamelAwsS3GrantReadACP";
    /**
     * Allows the grantee to write the ACL for the object. The value is a grantee expression: {@code id=} followed by
     * the canonical user ID, {@code emailAddress=} followed by the email address, or {@code uri=} followed by the URI
     * of the group.
     */
    @Metadata(label = "producer", description = """
            Allows the grantee to write the ACL for the object. The value is a grantee expression:
            `id=` followed by the canonical user ID, `emailAddress=` followed by the email address, or `uri=` followed
            by the URI of the group.""",
              javaType = "String")
    String GRANT_WRITE_ACP = "CamelAwsS3GrantWriteACP";
    /**
     * The operation that the producer performs, one of the values of the operation option, which this header replaces.
     */
    @Metadata(description = "The operation that the producer performs, one of the values of the operation option, which"
                            + " this header replaces.",
              javaType = "org.apache.camel.component.aws2.s3.AWS2S3Operations")
    String S3_OPERATION = "CamelAwsS3Operation";
    /**
     * The server-side encryption of the object as S3 returns it, such as AES256 or aws:kms, set by the consumer and the
     * getObject operation. The producer does not read it: use the useSSES3 or useAwsKMS option.
     */
    @Metadata(description = """
            The server-side encryption of the object as S3 returns it, such as AES256 or aws:kms, set by the consumer and
            the getObject operation. The producer does not read it: use the useSSES3 or useAwsKMS option.""",
              javaType = "String")
    String SERVER_SIDE_ENCRYPTION = "CamelAwsS3ServerSideEncryption";
    /**
     * When a lifecycle rule of the bucket expires the object, the expiry date and the ID of the rule (the
     * x-amz-expiration header of the response).
     */
    @Metadata(label = "consumer",
              description = "When a lifecycle rule of the bucket expires the object, the expiry date and the ID of the rule"
                            + " (the x-amz-expiration header of the response).",
              javaType = "String")
    String EXPIRATION_TIME = "CamelAwsS3ExpirationTime";
    /**
     * Amazon S3 can return this if your request involves a bucket that is either a source or destination in a
     * replication rule.
     */
    @Metadata(label = "consumer",
              description = "Amazon S3 can return this if your request involves a bucket that is either a source or destination in a replication rule.",
              javaType = "software.amazon.awssdk.services.s3.model.ReplicationStatus")
    String REPLICATION_STATUS = "CamelAwsS3ReplicationStatus";
    /**
     * The position of the first byte to get with the getObjectRange operation, counted from 0. Required by
     * getObjectRange.
     */
    @Metadata(label = "producer",
              description = "The position of the first byte to get with the getObjectRange operation, counted from 0."
                            + " Required by getObjectRange.",
              javaType = "String")
    String RANGE_START = "CamelAwsS3RangeStart";
    /**
     * The position of the last byte to get with the getObjectRange operation, included in the range. Required by
     * getObjectRange.
     */
    @Metadata(label = "producer",
              description = "The position of the last byte to get with the getObjectRange operation, included in the range."
                            + " Required by getObjectRange.",
              javaType = "String")
    String RANGE_END = "CamelAwsS3RangeEnd";
    /**
     * How long the link of the createDownloadLink operation is valid, in milliseconds. The default is one hour. A
     * presigned URL is valid for at most 7 days.
     */
    @Metadata(label = "producer",
              description = "How long the link of the createDownloadLink operation is valid, in milliseconds. The default"
                            + " is one hour. A presigned URL is valid for at most 7 days.",
              javaType = "Long")
    String DOWNLOAD_LINK_EXPIRATION_TIME = "CamelAwsS3DowloadLinkExpirationTime";
    /**
     * Whether the link of the createDownloadLink operation works from a browser, without other headers or payload than
     * the URL. Set by createDownloadLink.
     */
    @Metadata(label = "producer",
              description = "Whether the link of the createDownloadLink operation works from a browser, without other"
                            + " headers or payload than the URL. Set by createDownloadLink.",
              javaType = "boolean")
    String DOWNLOAD_LINK_BROWSER_COMPATIBLE = "CamelAwsS3DownloadLinkBrowserCompatible";
    /**
     * The HTTP headers that a request to the link of createDownloadLink must send, set when the link is not browser
     * compatible.
     */
    @Metadata(label = "producer",
              description = "The HTTP headers that a request to the link of createDownloadLink must send, set when the link"
                            + " is not browser compatible.",
              javaType = "Map<String, List<String>>")
    String DOWNLOAD_LINK_HTTP_REQUEST_HEADERS = "CamelAwsS3DownloadLinkHttpRequestHeaders";
    /**
     * The payload that a request to the link of createDownloadLink must send, set when the link is not browser
     * compatible and has a signed payload.
     */
    @Metadata(label = "producer",
              description = "The payload that a request to the link of createDownloadLink must send, set when the link is"
                            + " not browser compatible and has a signed payload.",
              javaType = "String")
    String DOWNLOAD_LINK_SIGNED_PAYLOAD = "CamelAwsS3DownloadLinkSignedPayload";
    /**
     * The user-defined metadata of the object (the x-amz-meta-* headers), as a map. An upload stores it with the object
     * (not in streaming upload mode), copyObject applies it with MetadataDirective.REPLACE when non-empty (which
     * replaces system metadata too, forwarding CamelAwsS3ContentType, CamelAwsS3ContentControl,
     * CamelAwsS3ContentDisposition and CamelAwsS3ContentEncoding when set), and the consumer and the getObject
     * operation set it. More details about metadata
     * https://docs.aws.amazon.com/AmazonS3/latest/userguide/UsingMetadata.html[here].
     */
    @Metadata(description = """
            The user-defined metadata of the object (the x-amz-meta-* headers), as a map. An upload stores it with the
            object (not in streaming upload mode), copyObject applies it with MetadataDirective.REPLACE when
            non-empty (which replaces system metadata too, forwarding CamelAwsS3ContentType, CamelAwsS3ContentControl,
            CamelAwsS3ContentDisposition and CamelAwsS3ContentEncoding when set), and the consumer and the getObject
            operation set it. More details about metadata
            https://docs.aws.amazon.com/AmazonS3/latest/userguide/UsingMetadata.html[here].""",
              javaType = "Map<String, String>")
    String METADATA = "CamelAwsS3Metadata";
    /**
     * The timestamp of the message: the last modified time of the object
     */
    @Metadata(description = "The timestamp of the message: the last modified time of the object", javaType = "long")
    String MESSAGE_TIMESTAMP = Exchange.MESSAGE_TIMESTAMP;
    /**
     * Set by the producer after most operations, and after a streaming upload: the HTTP status code of the response of
     * S3, as an Integer.
     */
    @Metadata(label = "producer",
              description = "Set by the producer after most operations, and after a streaming upload: the HTTP status code"
                            + " of the response of S3, as an Integer.",
              javaType = "Integer")
    String HTTP_RESPONSE_CODE = Exchange.HTTP_RESPONSE_CODE;

    /**
     * The prefix of the listObjects operation: only the objects whose key begins with it are listed. It replaces the
     * prefix option.
     */
    @Metadata(description = "The prefix of the listObjects operation: only the objects whose key begins with it are listed."
                            + " It replaces the prefix option.")
    String PREFIX = "CamelAwsS3Prefix";
    /**
     * The delimiter of the listObjects operation, which replaces the delimiter option: the keys that contain it after
     * the prefix are grouped into common prefixes and not listed as objects.
     */
    @Metadata(description = "The delimiter of the listObjects operation, which replaces the delimiter option: the keys that"
                            + " contain it after the prefix are grouped into common prefixes and not listed as objects.",
              javaType = "String")
    String DELIMITER = "CamelAwsS3Delimiter";
    /**
     * The continuation token of the listObjects and listBuckets operations. Set it to list the page that follows the
     * one a previous call returned. The producer sets it after the operation to the token of the next page, and removes
     * it when the page is the last one.
     */
    @Metadata(label = "producer",
              description = "The continuation token of the listObjects and listBuckets operations. Set it to list the page"
                            + " that follows the one a previous call returned. The producer sets it after the operation to"
                            + " the token of the next page, and removes it when the page is the last one.",
              javaType = "String")
    String CONTINUATION_TOKEN = "CamelAwsS3ContinuationToken";
    /**
     * The maximum number of objects that one listObjects call returns, or of buckets that one listBuckets call returns.
     * Amazon S3 caps it at 1000 for listObjects and at 10000 for listBuckets, and both caps are also the defaults.
     */
    @Metadata(label = "producer",
              description = "The maximum number of objects that one listObjects call returns, or of buckets that one"
                            + " listBuckets call returns. Amazon S3 caps it at 1000 for listObjects and at 10000 for"
                            + " listBuckets, and both caps are also the defaults.",
              javaType = "Integer")
    String MAX_KEYS = "CamelAwsS3MaxKeys";
    /**
     * Whether the listObjects or listBuckets answer was truncated, so that more pages follow. The producer sets it
     * after the operation.
     */
    @Metadata(label = "producer",
              description = "Whether the listObjects or listBuckets answer was truncated, so that more pages follow. The"
                            + " producer sets it after the operation.",
              javaType = "Boolean")
    String IS_TRUNCATED = "CamelAwsS3IsTruncated";
    /**
     * The getObject and copyObject operations get or copy the object only if its entity tag (ETag) is the one of this
     * header; otherwise S3 answers with the status 412 (Precondition Failed).
     */
    @Metadata(description = "The getObject and copyObject operations get or copy the object only if its entity tag (ETag)"
                            + " is the one of this header; otherwise S3 answers with the status 412 (Precondition Failed).",
              javaType = "String")
    String IF_MATCH_CONDITION = "CamelAwsS3IfMatchCondition";
    /**
     * The getObject and copyObject operations get or copy the object only if it was modified after this time, a
     * java.time.Instant; otherwise S3 answers with the status 304 (Not Modified) for getObject, and 412 (Precondition
     * Failed) for copyObject.
     */
    @Metadata(description = "The getObject and copyObject operations get or copy the object only if it was modified after"
                            + " this time, a java.time.Instant; otherwise S3 answers with the status 304 (Not Modified) for"
                            + " getObject, and 412 (Precondition Failed) for copyObject.",
              javaType = "String")
    String IF_MODIFIED_SINCE_CONDITION = "CamelAwsS3IfModifiedSinceCondition";
    /**
     * The getObject and copyObject operations get or copy the object only if its entity tag (ETag) is not the one of
     * this header; otherwise S3 answers with the status 304 (Not Modified) for getObject, and 412 (Precondition Failed)
     * for copyObject.
     */
    @Metadata(description = "The getObject and copyObject operations get or copy the object only if its entity tag (ETag)"
                            + " is not the one of this header; otherwise S3 answers with the status 304 (Not Modified) for"
                            + " getObject, and 412 (Precondition Failed) for copyObject.",
              javaType = "String")
    String IF_NONE_MATCH_CONDITION = "CamelAwsS3IfNoneMatchCondition";
    /**
     * The getObject and copyObject operations get or copy the object only if it was not modified after this time, a
     * java.time.Instant; otherwise S3 answers with the status 412 (Precondition Failed).
     */
    @Metadata(description = "The getObject and copyObject operations get or copy the object only if it was not modified"
                            + " after this time, a java.time.Instant; otherwise S3 answers with the status 412"
                            + " (Precondition Failed).",
              javaType = "String")
    String IF_UNMODIFIED_SINCE_CONDITION = "CamelAwsS3IfUnmodifiedSinceCondition";
    /**
     * The bucket that the producer operation uses, instead of the bucket of the endpoint. The producer uses the value
     * of the header as it is: Simple expressions are only evaluated in the bucket of the endpoint. Not used in
     * streaming upload mode.
     */
    @Metadata(description = "The bucket that the producer operation uses, instead of the bucket of the endpoint. The"
                            + " producer uses the value of the header as it is: Simple expressions are only evaluated in the"
                            + " bucket of the endpoint. Not used in streaming upload mode.",
              javaType = "String")
    String OVERRIDE_BUCKET_NAME = "CamelAwsS3OverrideBucketName";
    /**
     * The keys of the objects that the deleteObjects operation deletes. Required by deleteObjects.
     */
    @Metadata(label = "producer", description = "The keys of the objects that the deleteObjects operation deletes. Required by"
                                                + " deleteObjects.",
              javaType = "List<String>")
    String KEYS_TO_DELETE = "CamelAwsS3KeysToDelete";
    /**
     * The number of days that the copy of the object that the restoreObject operation restores stays available. The
     * default is 1.
     */
    @Metadata(label = "producer",
              description = "The number of days that the copy of the object that the restoreObject operation restores stays"
                            + " available. The default is 1.",
              javaType = "Integer")
    String RESTORE_DAYS = "CamelAwsS3RestoreDays";
    /**
     * The retrieval tier of the restoreObject operation: Standard (the default), Bulk or Expedited.
     */
    @Metadata(label = "producer",
              description = "The retrieval tier of the restoreObject operation: Standard (the default), Bulk or Expedited.",
              javaType = "String")
    String RESTORE_TIER = "CamelAwsS3RestoreTier";
    /**
     * The tags, as a map of key and value, that the putObjectTagging operation sets on the object, replacing its tags.
     * Required by putObjectTagging.
     */
    @Metadata(label = "producer",
              description = "The tags, as a map of key and value, that the putObjectTagging operation sets on the object,"
                            + " replacing its tags. Required by putObjectTagging.",
              javaType = "Map<String, String>")
    String OBJECT_TAGS = "CamelAwsS3ObjectTags";
    /**
     * The tags, as a map of key and value, that the putBucketTagging operation sets on the bucket, replacing its tags.
     * Required by putBucketTagging.
     */
    @Metadata(label = "producer",
              description = "The tags, as a map of key and value, that the putBucketTagging operation sets on the bucket,"
                            + " replacing its tags. Required by putBucketTagging.",
              javaType = "Map<String, String>")
    String BUCKET_TAGS = "CamelAwsS3BucketTags";
    /**
     * The bucket policy, as JSON, that the putBucketPolicy operation sets. Required by putBucketPolicy.
     */
    @Metadata(label = "producer",
              description = "The bucket policy, as JSON, that the putBucketPolicy operation sets. Required by"
                            + " putBucketPolicy.",
              javaType = "String")
    String BUCKET_POLICY = "CamelAwsS3BucketPolicy";
    /**
     * The versioning status that the putBucketVersioning operation sets: Enabled or Suspended. Required by
     * putBucketVersioning.
     */
    @Metadata(label = "producer",
              description = "The versioning status that the putBucketVersioning operation sets: Enabled or Suspended."
                            + " Required by putBucketVersioning.",
              javaType = "String")
    String VERSIONING_STATUS = "CamelAwsS3VersioningStatus";
    /**
     * The MFA delete status that the putBucketVersioning operation sets: Enabled or Disabled.
     */
    @Metadata(label = "producer",
              description = "The MFA delete status that the putBucketVersioning operation sets: Enabled or Disabled.",
              javaType = "String")
    String MFA_DELETE = "CamelAwsS3MfaDelete";
    /**
     * How long the link of the createUploadLink operation is valid, in milliseconds. The default is one hour. A
     * presigned URL is valid for at most 7 days.
     */
    @Metadata(label = "producer",
              description = "How long the link of the createUploadLink operation is valid, in milliseconds. The default is"
                            + " one hour. A presigned URL is valid for at most 7 days.",
              javaType = "Long")
    String UPLOAD_LINK_EXPIRATION_TIME = "CamelAwsS3UploadLinkExpirationTime";
    /**
     * Whether the link of the createUploadLink operation works from a browser, without other headers or payload than
     * the URL. Set by createUploadLink.
     */
    @Metadata(label = "producer",
              description = "Whether the link of the createUploadLink operation works from a browser, without other headers"
                            + " or payload than the URL. Set by createUploadLink.",
              javaType = "boolean")
    String UPLOAD_LINK_BROWSER_COMPATIBLE = "CamelAwsS3UploadLinkBrowserCompatible";
    /**
     * The HTTP headers that a request to the link of createUploadLink must send, set when the link is not browser
     * compatible.
     */
    @Metadata(label = "producer",
              description = "The HTTP headers that a request to the link of createUploadLink must send, set when the link"
                            + " is not browser compatible.",
              javaType = "Map<String, List<String>>")
    String UPLOAD_LINK_HTTP_REQUEST_HEADERS = "CamelAwsS3UploadLinkHttpRequestHeaders";
    /**
     * The payload that a request to the link of createUploadLink must send, set when the link is not browser compatible
     * and has a signed payload.
     */
    @Metadata(label = "producer",
              description = "The payload that a request to the link of createUploadLink must send, set when the link is"
                            + " not browser compatible and has a signed payload.",
              javaType = "String")
    String UPLOAD_LINK_SIGNED_PAYLOAD = "CamelAwsS3UploadLinkSignedPayload";

}
