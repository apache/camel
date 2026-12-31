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
import org.apache.camel.RuntimeCamelException;
import org.apache.camel.component.aws.common.AwsCommonConfiguration;
import org.apache.camel.component.aws2.s3.stream.AWSS3NamingStrategyEnum;
import org.apache.camel.component.aws2.s3.stream.AWSS3RestartingPolicyEnum;
import org.apache.camel.spi.Metadata;
import org.apache.camel.spi.UriParam;
import org.apache.camel.spi.UriParams;
import software.amazon.awssdk.core.Protocol;
import software.amazon.awssdk.services.s3.S3Client;
import software.amazon.awssdk.services.s3.presigner.S3Presigner;

@UriParams
public class AWS2S3Configuration implements Cloneable, AwsCommonConfiguration {

    private String bucketName;
    @UriParam(label = "advanced",
              description = "To use a custom software.amazon.awssdk.services.s3.S3Client, which is autowired when the"
                            + " registry has a single one. When this option is set, the credentials, region, proxy,"
                            + " endpoint override, forcePathStyle and trustAllCertificates options are not used for the"
                            + " client. The endpoint does not close a client that is set or autowired.")
    @Metadata(autowired = true)
    private S3Client amazonS3Client;
    @UriParam(label = "advanced",
              description = "To use a custom software.amazon.awssdk.services.s3.presigner.S3Presigner for the"
                            + " createDownloadLink and createUploadLink operations, which is autowired when the registry has"
                            + " a single one. When it is not set, the producer creates a presigner for each link from the"
                            + " credentials, region, forcePathStyle and uriEndpointOverride options, and closes it after use.")
    @Metadata(autowired = true)
    private S3Presigner amazonS3Presigner;
    @UriParam(label = "security", security = "secret",
              description = "The access key ID of the AWS credentials, used together with the secretKey option. The"
                            + " endpoint requires it, unless amazonS3Client is set or useDefaultCredentialsProvider,"
                            + " useProfileCredentialsProvider or useSessionCredentials is true. Session credentials"
                            + " (useSessionCredentials) use it too, together with the sessionToken option.")
    private String accessKey;
    @UriParam(label = "security", security = "secret",
              description = "The secret access key of the AWS credentials, used together with the accessKey option. The"
                            + " endpoint requires it, unless amazonS3Client is set or useDefaultCredentialsProvider,"
                            + " useProfileCredentialsProvider or useSessionCredentials is true. Session credentials"
                            + " (useSessionCredentials) use it too, together with the sessionToken option.")
    private String secretKey;
    @UriParam(label = "security", security = "secret",
              description = "The session token of temporary AWS credentials, for example of an assumed IAM role. It is"
                            + " used only when useSessionCredentials is true, together with the accessKey and secretKey"
                            + " options. All three are then required: if one of the three is missing, creating the"
                            + " client fails.")
    private String sessionToken;
    @UriParam(label = "consumer",
              description = "The key of the one object to consume. When it is set, each poll gets this object instead of"
                            + " listing the bucket, and the endpoint does not check at startup that the bucket exists (so"
                            + " autoCreateBucket and policy are not applied).")
    private String fileName;
    @UriParam(description = "Only the objects whose key begins with this prefix are listed: by the consumer (the Prefix of"
                            + " its ListObjectsV2 request) and by the listObjects operation, where the CamelAwsS3Prefix"
                            + " header replaces it. The removePrefixOnMove option also uses it.")
    private String prefix;
    @UriParam(description = "The delimiter of the ListObjectsV2 request of the consumer and of the listObjects operation,"
                            + " where the CamelAwsS3Delimiter header replaces it. S3 groups the keys that contain the"
                            + " delimiter after the prefix into common prefixes and does not return them as objects: for"
                            + " example the delimiter / with the prefix logs/ lists only the objects directly under logs/,"
                            + " not those under logs/2024/.")
    private String delimiter;
    @UriParam(label = "consumer",
              description = "The key of a done file: when it is set, a poll consumes objects only when an object with this"
                            + " key exists in the bucket (checked with HeadObject at the start of each poll). It is one"
                            + " fixed key, not a pattern. The done file is listed and consumed like the other objects,"
                            + " unless the prefix option leaves it out.")
    private String doneFileName;
    @UriParam(label = "consumer", defaultValue = "true",
              description = "Whether the consumer consumes the folder objects: the zero-byte objects whose key ends"
                            + " with / and the objects whose Content-Type starts with application/x-directory (such as"
                            + " the S3 console creates for a folder). When false, they are skipped and stay in the"
                            + " bucket; zero-byte objects whose key ends with / are skipped before getting or heading"
                            + " them.")
    private boolean includeFolders = true;
    @UriParam(enums = "ap-south-2,ap-south-1,eu-south-1,eu-south-2,us-gov-east-1,me-central-1,il-central-1,ca-central-1,eu-central-1,us-iso-west-1,eu-central-2,eu-isoe-west-1,us-west-1,us-west-2,af-south-1,eu-north-1,eu-west-3,eu-west-2,eu-west-1,ap-northeast-3,ap-northeast-2,ap-northeast-1,me-south-1,sa-east-1,ap-east-1,cn-north-1,ca-west-1,us-gov-west-1,ap-southeast-1,ap-southeast-2,us-iso-east-1,ap-southeast-3,ap-southeast-4,us-east-1,us-east-2,cn-northwest-1,us-isob-east-1,aws-global,aws-cn-global,aws-us-gov-global,aws-iso-global,aws-iso-b-global",
              description = "The ID of the AWS region of the S3 client, in lower case, for example eu-west-1 (the value of"
                            + " Region.EU_WEST_1.id()). autoCreateBucket creates the bucket in this region. If not set,"
                            + " the AWS SDK resolves the region itself, for example from the AWS_REGION environment"
                            + " variable.")
    private String region;
    @UriParam(description = "Whether the S3 client uses path-style requests, with the bucket name in the path of the URL"
                            + " (https://s3.eu-west-1.amazonaws.com/mybucket/key), instead of virtual-hosted-style requests,"
                            + " with the bucket name in the host name (https://mybucket.s3.eu-west-1.amazonaws.com/key)."
                            + " Many S3-compatible stores used with uriEndpointOverride need it.")
    private boolean forcePathStyle;
    @UriParam(label = "consumer", defaultValue = "true",
              description = "Whether to delete each consumed object from the bucket after its exchange completes"
                            + " successfully. If the exchange fails, the object is not deleted, and a later poll consumes"
                            + " it again. When false, the polls consume the same objects again and again: use the"
                            + " Idempotent Consumer EIP to filter out the duplicates, for example on the CamelAwsS3Key"
                            + " header. With moveAfterRead, the object is deleted after it is copied.")
    private boolean deleteAfterRead = true;
    @UriParam(label = "consumer",
              description = "Whether to copy each consumed object to the destinationBucket after its exchange completes"
                            + " successfully, with the key destinationBucketPrefix + key + destinationBucketSuffix. The"
                            + " object is removed from the bucket only by deleteAfterRead (true by default): with"
                            + " deleteAfterRead false, it is copied, not moved. If the exchange fails, nothing is copied.")
    private boolean moveAfterRead;
    @UriParam(label = "consumer", defaultValue = "false",
              description = "Whether moveAfterRead removes the value of the prefix option from the start of the object"
                            + " key, before it adds destinationBucketPrefix and destinationBucketSuffix: with the prefix"
                            + " demo/notify/ and the destinationBucketPrefix demo/archive/, the object"
                            + " demo/notify/example.txt is copied as demo/archive/example.txt, and without"
                            + " destinationBucketPrefix as example.txt.")
    private boolean removePrefixOnMove;
    @UriParam(label = "consumer",
              description = "The bucket that moveAfterRead copies the consumed objects to. The consumer checks at startup"
                            + " that it exists, and creates it when autoCreateBucket is true.")
    private String destinationBucket;
    @UriParam(label = "consumer",
              description = "A prefix that moveAfterRead puts before the key of the object in the destinationBucket, for"
                            + " example archive/. It can be a Simple expression, evaluated with the exchange of the object.")
    @Metadata(supportSimpleExpression = true)
    private String destinationBucketPrefix;
    @UriParam(label = "consumer",
              description = "A suffix that moveAfterRead appends to the key of the object in the destinationBucket, after"
                            + " its extension, for example .processed. It can be a Simple expression, evaluated with the"
                            + " exchange of the object.")
    @Metadata(supportSimpleExpression = true)
    private String destinationBucketSuffix;
    @UriParam(label = "producer",
              description = "Whether to delete the local file after it is uploaded, when the message body is a"
                            + " java.io.File (for example from the file component). Bodies of other types are not"
                            + " affected. Not used in streaming upload mode.")
    private boolean deleteAfterWrite;
    @UriParam(label = "producer",
              description = "Whether the producer uploads a body of at least partSize bytes with a multipart upload"
                            + " (CreateMultipartUpload, UploadPart for each part of partSize bytes, then"
                            + " CompleteMultipartUpload). A smaller body is uploaded with a single PutObject. If a part"
                            + " fails, the multipart upload is aborted. In streaming upload mode, the parts are uploaded"
                            + " as the data of a batch is buffered, instead of the whole batch when it is complete.")
    private boolean multiPartUpload;
    @UriParam(label = "producer", defaultValue = "" + 25 * 1024 * 1024,
              description = "The size in bytes of each part of a multipart upload, used when multiPartUpload is true. A"
                            + " body smaller than it is uploaded with a single PutObject. S3 requires each part except the"
                            + " last to be at least 5 MiB (5242880 bytes), and accepts at most 10,000 parts and 5 GiB per"
                            + " part. In streaming upload mode, it must also fit in an int.")
    private long partSize = (long) 25 * 1024 * 1024;
    @UriParam(description = "A bucket policy, as JSON, that the endpoint sets on the bucket with PutBucketPolicy when it"
                            + " starts. It is set only when the bucket does not exist yet, after autoCreateBucket created"
                            + " it: the policy of an existing bucket is not changed.")
    private String policy;
    @UriParam(label = "producer",
              description = "The storage class of the uploaded or copied objects, a value of the S3 StorageClass such as"
                            + " STANDARD_IA, INTELLIGENT_TIERING or GLACIER. The CamelAwsS3StorageClass header replaces"
                            + " it. It applies to PutObject, multipart uploads (including streaming upload mode), and"
                            + " copyObject.")
    private String storageClass;

    @UriParam(label = "proxy", enums = "HTTP,HTTPS", defaultValue = "HTTPS",
              description = "The protocol of the proxy that the S3 client uses. It is used only when the proxyHost and"
                            + " proxyPort options are both set.")
    private Protocol proxyProtocol = Protocol.HTTPS;
    @UriParam(label = "proxy",
              description = "The host name of the proxy that the S3 client uses. The client uses a proxy only when the"
                            + " proxyPort option is set too.")
    private String proxyHost;
    @UriParam(label = "proxy",
              description = "The port of the proxy that the S3 client uses. The client uses a proxy only when the"
                            + " proxyHost option is set too.")
    private Integer proxyPort;
    @UriParam(label = "consumer", defaultValue = "true",
              description = "Whether the consumer reads the content of each object into the message body as a byte array,"
                            + " and then closes the object stream. When false, the body is the object stream itself (a"
                            + " ResponseInputStream of the AWS SDK), which holds an HTTP connection of the S3 client until"
                            + " it is closed: autocloseBody closes it when the exchange completes, otherwise the route"
                            + " must close it. ignoreBody takes precedence over this option.")
    private boolean includeBody = true;
    @UriParam(label = "common", defaultValue = "false",
              description = "Whether to get only the metadata of the objects, without their content: the consumer and the"
                            + " getObject operation send a HeadObject request instead of GetObject, set the same headers,"
                            + " and set no body (the consumer) or keep the body (getObject). The headBucket operation then"
                            + " keeps the body too. It takes precedence over includeBody.")
    private boolean ignoreBody;
    @UriParam(label = "producer",
              description = "The operation that the producer performs. The CamelAwsS3Operation header replaces this"
                            + " option. When neither is set, the producer uploads the message body (PutObject, or a"
                            + " multipart upload with multiPartUpload). In streaming upload mode, the producer only"
                            + " uploads and does not use it.")
    private AWS2S3Operations operation;
    @UriParam(label = "consumer,advanced", defaultValue = "true",
              description = "Whether the consumer closes the object stream when the exchange completes, when includeBody"
                            + " is false and the body is the stream. When false, the route must close the stream, otherwise"
                            + " the HTTP connection that it holds does not go back to the connection pool of the S3"
                            + " client. Not used when includeBody is true, as the stream is then closed once read.")
    private boolean autocloseBody = true;
    @UriParam(label = "common", defaultValue = "false",
              description = "Whether to create the bucket (CreateBucket) when the endpoint starts and HeadBucket answers"
                            + " that it does not exist. With moveAfterRead, the consumer also creates the"
                            + " destinationBucket. When false, a missing bucket is not created, and the operations on it"
                            + " fail. Not used when fileName is set.")
    private boolean autoCreateBucket;
    @UriParam(label = "producer,advanced", defaultValue = "false",
              description = "Whether to encrypt the uploaded objects with SSE-KMS (server-side encryption with AWS KMS"
                            + " keys), with the KMS key of the awsKMSKeyId option. It applies to PutObject, multipart"
                            + " uploads (also in streaming upload mode) and the copy of copyObject. Without awsKMSKeyId,"
                            + " S3 uses the AWS managed key aws/s3.")
    private boolean useAwsKMS;
    @UriParam(label = "producer,advanced",
              description = "The AWS KMS key (key ID, key ARN or alias) that encrypts the uploaded objects when useAwsKMS"
                            + " is true.")
    private String awsKMSKeyId;
    @UriParam(label = "common,advanced", defaultValue = "false",
              description = "Whether to use server-side encryption with a customer-provided key (SSE-C), the key of the"
                            + " customerKeyId, customerKeyMD5 and customerAlgorithm options. The key is sent with the get of"
                            + " each consumed object, and by the producer with PutObject, multipart uploads (also in"
                            + " streaming upload mode), getObject, getObjectRange, headObject and copyObject (for the"
                            + " source and the copy). S3 needs the same key to read an object stored with it. Amazon S3 blocks SSE-C by"
                            + " default on the general purpose buckets created since April 2026 and rejects the uploads"
                            + " with a 403 AccessDenied: allow it on the bucket first, with PutBucketEncryption and"
                            + " BlockedEncryptionTypes set to NONE.")
    private boolean useCustomerKey;
    @UriParam(label = "common,advanced", security = "secret",
              description = "The customer-provided key of SSE-C, used when useCustomerKey is true: the 256-bit key"
                            + " itself, base64-encoded, not an ID. In an endpoint URI, use RAW() around it, as a base64"
                            + " value can contain + and / characters.")
    private String customerKeyId;
    @UriParam(label = "common,advanced",
              description = "The base64-encoded 128-bit MD5 digest of the customer-provided key of customerKeyId, which S3"
                            + " uses to check that it received the key without error. Used when useCustomerKey is true.")
    private String customerKeyMD5;
    @UriParam(label = "common,advanced",
              description = "The encryption algorithm of SSE-C, used when useCustomerKey is true. S3 supports only"
                            + " AES256.")
    private String customerAlgorithm;
    @UriParam(label = "producer,advanced", defaultValue = "false",
              description = "Whether to encrypt the uploaded objects with SSE-S3 (server-side encryption with Amazon S3"
                            + " managed keys, AES256). It applies to PutObject, multipart uploads (also in streaming upload"
                            + " mode) and the copy of copyObject.")
    private boolean useSSES3;
    @UriParam(label = "producer,advanced", defaultValue = "false",
              description = "Whether an upload stores the object only if no object with its key exists in the bucket"
                            + " yet: the producer sends If-None-Match: * with PutObject and with CompleteMultipartUpload,"
                            + " and S3 rejects the upload with the status 412 (Precondition Failed) when the key exists."
                            + " Not used by copyObject, nor in streaming upload mode.")
    private boolean conditionalWritesEnabled;
    @UriParam(label = "security",
              description = "Whether to load the credentials with the default credentials provider chain of the AWS SDK,"
                            + " which looks in system properties, environment variables, the shared credentials and config"
                            + " files, and the container or instance role. It takes precedence over the other credentials"
                            + " options.")
    private boolean useDefaultCredentialsProvider;
    @UriParam(label = "security",
              description = "Whether to load the credentials from a profile of the AWS shared credentials and config files,"
                            + " the one of the profileCredentialsName option. It is not used when"
                            + " useDefaultCredentialsProvider is true, and it takes precedence over the session and static"
                            + " credentials.")
    private boolean useProfileCredentialsProvider;
    @UriParam(label = "security",
              description = "Whether to use temporary credentials made of the accessKey, secretKey and sessionToken options,"
                            + " for example those of an assumed IAM role. It is not used when useDefaultCredentialsProvider"
                            + " or useProfileCredentialsProvider is true.")
    private boolean useSessionCredentials;
    @UriParam(label = "security",
              description = "The name of the profile in the AWS shared credentials and config files, used when"
                            + " useProfileCredentialsProvider is true. If not set, the AWS SDK uses its default profile,"
                            + " which the AWS_PROFILE environment variable can change.")
    private String profileCredentialsName;
    @UriParam(label = "producer",
              description = "The key of the object for the producer operations, used when the CamelAwsS3Key header is not"
                            + " set. It can be a Simple expression, such as ${header.name}, evaluated for each message. In"
                            + " streaming upload mode it is required, and the uploaded objects are named from it by the"
                            + " namingStrategy: the header and Simple expressions are not used there.")
    @Metadata(supportSimpleExpression = true)
    private String keyName;
    @UriParam(description = "Whether the S3 client sends the requests to the URI of the uriEndpointOverride option instead"
                            + " of the S3 endpoint of the region. It has no effect when uriEndpointOverride is not set.")
    private boolean overrideEndpoint;
    @UriParam(label = "security", security = "insecure:ssl",
              description = "Whether the S3 client accepts any TLS certificate of the server without checking it. It"
                            + " applies whether or not the endpoint is overridden. Use it only for tests, for example with a"
                            + " local emulator.")
    private boolean trustAllCertificates;
    @UriParam(description = "The URI that the S3 client sends the requests to, for example http://localhost:9000 for a"
                            + " local S3-compatible store. The client uses it only when overrideEndpoint is true, while the"
                            + " presigner of createDownloadLink and createUploadLink uses it whenever it is set.")
    private String uriEndpointOverride;
    @UriParam(description = "Whether the producer operations take their request from the message body: the request of"
                            + " the AWS SDK for the operation, such as a GetObjectRequest for getObject or a"
                            + " ListObjectsV2Request for listObjects. The upload (no operation), listBuckets, headBucket,"
                            + " headObject, createDownloadLink and createUploadLink do not use it.")
    private boolean pojoRequest;
    @UriParam(label = "producer",
              description = "Whether the producer uploads the messages in streaming upload mode: it buffers the data of"
                            + " the messages and writes it to objects with multipart uploads, one object for each batch."
                            + " A batch is complete at batchMessageNumber messages or batchSize bytes, when"
                            + " streamingUploadTimeout runs, or when the producer stops. The objects are named from"
                            + " keyName by the namingStrategy. In this mode the operation option and the headers that"
                            + " name the key or the bucket are not used.")
    private boolean streamingUploadMode;
    @UriParam(defaultValue = "10", label = "producer",
              description = "The number of messages after which a batch is complete in streaming upload mode: its object"
                            + " is uploaded, and the next message starts a new object.")
    private int batchMessageNumber = 10;
    @UriParam(defaultValue = "1000000", label = "producer",
              description = "The size in bytes after which a batch is complete in streaming upload mode: when the buffered"
                            + " data reaches it, the object is uploaded and the next data starts a new object, so the"
                            + " data of a large message can be split between two objects.")
    private int batchSize = 1000000;
    @UriParam(defaultValue = "1000000", label = "producer",
              description = "The number of bytes that the producer reads from the message body at a time in streaming"
                            + " upload mode, when multiPartUpload is false (with multiPartUpload, it reads up to partSize"
                            + " bytes). The batchSize is checked after each read.")
    private int bufferSize = 1000000;
    @UriParam(defaultValue = "progressive", label = "producer",
              description = "How the objects of the batches are named from keyName in streaming upload mode: progressive"
                            + " adds a counter before the extension (the first object is keyName itself, then name-1.ext,"
                            + " name-2.ext and so on), random adds a random UUID, and timestamp adds the time the upload"
                            + " started, in milliseconds. Not used with timestampGroupingEnabled.")
    private AWSS3NamingStrategyEnum namingStrategy = AWSS3NamingStrategyEnum.progressive;
    @UriParam(label = "producer",
              description = "The interval in milliseconds at which the producer completes the open uploads in streaming"
                            + " upload mode, whatever their number of messages or size, so that buffered data does not"
                            + " wait for batchMessageNumber or batchSize. It is a fixed interval, not counted from the last"
                            + " message. 0 turns it off.")
    private long streamingUploadTimeout;
    @UriParam(defaultValue = "override", label = "producer",
              description = "Where the progressive namingStrategy starts counting when the producer starts in streaming"
                            + " upload mode: override starts again from keyName, so the new objects replace the objects"
                            + " written before; lastPart finds the most recently modified object whose key starts with"
                            + " keyName (without its extension) and continues after its number. Only used with the"
                            + " progressive namingStrategy.")
    private AWSS3RestartingPolicyEnum restartingPolicy = AWSS3RestartingPolicyEnum.override;
    @UriParam(label = "producer",
              description = "Whether in streaming upload mode the producer writes the messages to one object for each"
                            + " time window of timestampWindowSizeMillis, by the timestamp in the timestampHeaderName"
                            + " header, instead of naming the objects by the namingStrategy. The objects are named from"
                            + " keyName and the window in UTC, for example name_20240101_0800_0800-0805.txt. Only used in"
                            + " streaming upload mode.")
    private boolean timestampGroupingEnabled;
    @UriParam(defaultValue = "300000", label = "producer",
              description = "The length in milliseconds of the time windows of timestampGroupingEnabled. The windows"
                            + " start at multiples of it since the epoch: 300000 (5 minutes) gives the windows 08:00-08:05,"
                            + " 08:05-08:10 and so on.")
    private long timestampWindowSizeMillis = 300000; // 5 minutes default
    @UriParam(defaultValue = "CamelMessageTimestamp", label = "producer",
              description = "The name of the header with the timestamp of each message for timestampGroupingEnabled: a"
                            + " Long or a String of milliseconds since the epoch, or a java.util.Date. A message without a"
                            + " valid timestamp goes to the window of the current time.")
    private String timestampHeaderName = Exchange.MESSAGE_TIMESTAMP;

    public long getPartSize() {
        return partSize;
    }

    /**
     * The size in bytes of each part of a multipart upload, used when multiPartUpload is true. A body smaller than it
     * is uploaded with a single PutObject. S3 requires each part except the last to be at least 5 MiB (5242880 bytes),
     * and accepts at most 10,000 parts and 5 GiB per part. In streaming upload mode, it must also fit in an int.
     */
    public void setPartSize(long partSize) {
        this.partSize = partSize;
    }

    public boolean isMultiPartUpload() {
        return multiPartUpload;
    }

    /**
     * Whether the producer uploads a body of at least partSize bytes with a multipart upload (CreateMultipartUpload,
     * UploadPart for each part of partSize bytes, then CompleteMultipartUpload). A smaller body is uploaded with a
     * single PutObject. If a part fails, the multipart upload is aborted. In streaming upload mode, the parts are
     * uploaded as the data of a batch is buffered, instead of the whole batch when it is complete.
     */
    public void setMultiPartUpload(boolean multiPartUpload) {
        this.multiPartUpload = multiPartUpload;
    }

    public String getAccessKey() {
        return accessKey;
    }

    /**
     * The access key ID of the AWS credentials, used together with the secretKey option. The endpoint requires it,
     * unless amazonS3Client is set or useDefaultCredentialsProvider, useProfileCredentialsProvider or
     * useSessionCredentials is true. Session credentials (useSessionCredentials) use it too, together with the
     * sessionToken option.
     */
    public void setAccessKey(String accessKey) {
        this.accessKey = accessKey;
    }

    public String getSecretKey() {
        return secretKey;
    }

    /**
     * The secret access key of the AWS credentials, used together with the accessKey option. The endpoint requires it,
     * unless amazonS3Client is set or useDefaultCredentialsProvider, useProfileCredentialsProvider or
     * useSessionCredentials is true. Session credentials (useSessionCredentials) use it too, together with the
     * sessionToken option.
     */
    public void setSecretKey(String secretKey) {
        this.secretKey = secretKey;
    }

    public String getSessionToken() {
        return sessionToken;
    }

    /**
     * The session token of temporary AWS credentials, for example of an assumed IAM role. It is used only when
     * useSessionCredentials is true, together with the accessKey and secretKey options. All three are then required: if
     * one of the three is missing, creating the client fails.
     */
    public void setSessionToken(String sessionToken) {
        this.sessionToken = sessionToken;
    }

    public S3Client getAmazonS3Client() {
        return amazonS3Client;
    }

    /**
     * To use a custom software.amazon.awssdk.services.s3.S3Client, which is autowired when the registry has a single
     * one. When this option is set, the credentials, region, proxy, endpoint override, forcePathStyle and
     * trustAllCertificates options are not used for the client. The endpoint does not close a client that is set or
     * autowired.
     */
    public void setAmazonS3Client(S3Client amazonS3Client) {
        this.amazonS3Client = amazonS3Client;
    }

    public String getPrefix() {
        return prefix;
    }

    /**
     * Only the objects whose key begins with this prefix are listed: by the consumer (the Prefix of its ListObjectsV2
     * request) and by the listObjects operation, where the CamelAwsS3Prefix header replaces it. The removePrefixOnMove
     * option also uses it.
     */
    public void setPrefix(String prefix) {
        this.prefix = prefix;
    }

    public String getDelimiter() {
        return delimiter;
    }

    /**
     * The delimiter of the ListObjectsV2 request of the consumer and of the listObjects operation, where the
     * CamelAwsS3Delimiter header replaces it. S3 groups the keys that contain the delimiter after the prefix into
     * common prefixes and does not return them as objects: for example the delimiter / with the prefix logs/ lists only
     * the objects directly under logs/, not those under logs/2024/.
     */
    public void setDelimiter(String delimiter) {
        this.delimiter = delimiter;
    }

    public String getDoneFileName() {
        return doneFileName;
    }

    /**
     * The key of a done file: when it is set, a poll consumes objects only when an object with this key exists in the
     * bucket (checked with HeadObject at the start of each poll). It is one fixed key, not a pattern. The done file is
     * listed and consumed like the other objects, unless the prefix option leaves it out.
     */
    public void setDoneFileName(String doneFileName) {
        this.doneFileName = doneFileName;
    }

    /**
     * Whether the consumer consumes the folder objects: the zero-byte objects whose key ends with / and the objects
     * whose Content-Type starts with application/x-directory (such as the S3 console creates for a folder). When false,
     * they are skipped and stay in the bucket; zero-byte objects whose key ends with / are skipped before getting or
     * heading them.
     */
    public void setIncludeFolders(boolean includeFolders) {
        this.includeFolders = includeFolders;
    }

    public boolean isIncludeFolders() {
        return includeFolders;
    }

    public String getBucketName() {
        return bucketName;
    }

    public void setBucketName(String bucketName) {
        this.bucketName = bucketName;
    }

    public String getFileName() {
        return fileName;
    }

    /**
     * The key of the one object to consume. When it is set, each poll gets this object instead of listing the bucket,
     * and the endpoint does not check at startup that the bucket exists (so autoCreateBucket and policy are not
     * applied).
     */
    public void setFileName(String fileName) {
        this.fileName = fileName;
    }

    public String getRegion() {
        return region;
    }

    /**
     * The ID of the AWS region of the S3 client, in lower case, for example eu-west-1 (the value of
     * Region.EU_WEST_1.id()). autoCreateBucket creates the bucket in this region. If not set, the AWS SDK resolves the
     * region itself, for example from the AWS_REGION environment variable.
     */
    public void setRegion(String region) {
        this.region = region;
    }

    /**
     * Whether the consumer reads the content of each object into the message body as a byte array, and then closes the
     * object stream. When false, the body is the object stream itself (a ResponseInputStream of the AWS SDK), which
     * holds an HTTP connection of the S3 client until it is closed: autocloseBody closes it when the exchange
     * completes, otherwise the route must close it. ignoreBody takes precedence over this option.
     */
    public void setIncludeBody(boolean includeBody) {
        this.includeBody = includeBody;
    }

    public boolean isIncludeBody() {
        return includeBody;
    }

    public boolean isIgnoreBody() {
        return ignoreBody;
    }

    /**
     * Whether to get only the metadata of the objects, without their content: the consumer and the getObject operation
     * send a HeadObject request instead of GetObject, set the same headers, and set no body (the consumer) or keep the
     * body (getObject). The headBucket operation then keeps the body too. It takes precedence over includeBody.
     */
    public void setIgnoreBody(boolean ignoreBody) {
        this.ignoreBody = ignoreBody;
    }

    public boolean isDeleteAfterRead() {
        return deleteAfterRead;
    }

    /**
     * Whether to delete each consumed object from the bucket after its exchange completes successfully. If the exchange
     * fails, the object is not deleted, and a later poll consumes it again. When false, the polls consume the same
     * objects again and again: use the Idempotent Consumer EIP to filter out the duplicates, for example on the
     * CamelAwsS3Key header. With moveAfterRead, the object is deleted after it is copied.
     */
    public void setDeleteAfterRead(boolean deleteAfterRead) {
        this.deleteAfterRead = deleteAfterRead;
    }

    public boolean isMoveAfterRead() {
        return moveAfterRead;
    }

    /**
     * Whether to copy each consumed object to the destinationBucket after its exchange completes successfully, with the
     * key destinationBucketPrefix + key + destinationBucketSuffix. The object is removed from the bucket only by
     * deleteAfterRead (true by default): with deleteAfterRead false, it is copied, not moved. If the exchange fails,
     * nothing is copied.
     */
    public void setMoveAfterRead(boolean moveAfterRead) {
        this.moveAfterRead = moveAfterRead;
    }

    public boolean isRemovePrefixOnMove() {
        return removePrefixOnMove;
    }

    /**
     * Whether moveAfterRead removes the value of the prefix option from the start of the object key, before it adds
     * destinationBucketPrefix and destinationBucketSuffix: with the prefix demo/notify/ and the destinationBucketPrefix
     * demo/archive/, the object demo/notify/example.txt is copied as demo/archive/example.txt, and without
     * destinationBucketPrefix as example.txt.
     */
    public void setRemovePrefixOnMove(boolean removePrefixOnMove) {
        this.removePrefixOnMove = removePrefixOnMove;
    }

    public String getDestinationBucket() {
        return destinationBucket;
    }

    /**
     * The bucket that moveAfterRead copies the consumed objects to. The consumer checks at startup that it exists, and
     * creates it when autoCreateBucket is true.
     */
    public void setDestinationBucket(String destinationBucket) {
        this.destinationBucket = destinationBucket;
    }

    public String getDestinationBucketPrefix() {
        return destinationBucketPrefix;
    }

    /**
     * A prefix that moveAfterRead puts before the key of the object in the destinationBucket, for example archive/. It
     * can be a Simple expression, evaluated with the exchange of the object.
     */
    public void setDestinationBucketPrefix(String destinationBucketPrefix) {
        this.destinationBucketPrefix = destinationBucketPrefix;
    }

    public String getDestinationBucketSuffix() {
        return destinationBucketSuffix;
    }

    /**
     * A suffix that moveAfterRead appends to the key of the object in the destinationBucket, after its extension, for
     * example .processed. It can be a Simple expression, evaluated with the exchange of the object.
     */
    public void setDestinationBucketSuffix(String destinationBucketSuffix) {
        this.destinationBucketSuffix = destinationBucketSuffix;
    }

    public boolean isDeleteAfterWrite() {
        return deleteAfterWrite;
    }

    /**
     * Whether to delete the local file after it is uploaded, when the message body is a java.io.File (for example from
     * the file component). Bodies of other types are not affected. Not used in streaming upload mode.
     */
    public void setDeleteAfterWrite(boolean deleteAfterWrite) {
        this.deleteAfterWrite = deleteAfterWrite;
    }

    public String getPolicy() {
        return policy;
    }

    /**
     * A bucket policy, as JSON, that the endpoint sets on the bucket with PutBucketPolicy when it starts. It is set
     * only when the bucket does not exist yet, after autoCreateBucket created it: the policy of an existing bucket is
     * not changed.
     */
    public void setPolicy(String policy) {
        this.policy = policy;
    }

    public String getStorageClass() {
        return storageClass;
    }

    /**
     * The storage class of the uploaded or copied objects, a value of the S3 StorageClass such as STANDARD_IA,
     * INTELLIGENT_TIERING or GLACIER. The CamelAwsS3StorageClass header replaces it. It applies to PutObject, multipart
     * uploads (including streaming upload mode), and copyObject.
     */
    public void setStorageClass(String storageClass) {
        this.storageClass = storageClass;
    }

    public Protocol getProxyProtocol() {
        return proxyProtocol;
    }

    /**
     * The protocol of the proxy that the S3 client uses. It is used only when the proxyHost and proxyPort options are
     * both set.
     */
    public void setProxyProtocol(Protocol proxyProtocol) {
        this.proxyProtocol = proxyProtocol;
    }

    public String getProxyHost() {
        return proxyHost;
    }

    /**
     * The host name of the proxy that the S3 client uses. The client uses a proxy only when the proxyPort option is set
     * too.
     */
    public void setProxyHost(String proxyHost) {
        this.proxyHost = proxyHost;
    }

    public Integer getProxyPort() {
        return proxyPort;
    }

    /**
     * The port of the proxy that the S3 client uses. The client uses a proxy only when the proxyHost option is set too.
     */
    public void setProxyPort(Integer proxyPort) {
        this.proxyPort = proxyPort;
    }

    public AWS2S3Operations getOperation() {
        return operation;
    }

    /**
     * The operation that the producer performs. The CamelAwsS3Operation header replaces this option. When neither is
     * set, the producer uploads the message body (PutObject, or a multipart upload with multiPartUpload). In streaming
     * upload mode, the producer only uploads and does not use it.
     */
    public void setOperation(AWS2S3Operations operation) {
        this.operation = operation;
    }

    public boolean isAutocloseBody() {
        return autocloseBody;
    }

    /**
     * Whether the consumer closes the object stream when the exchange completes, when includeBody is false and the body
     * is the stream. When false, the route must close the stream, otherwise the HTTP connection that it holds does not
     * go back to the connection pool of the S3 client. Not used when includeBody is true, as the stream is then closed
     * once read.
     */
    public void setAutocloseBody(boolean autocloseBody) {
        this.autocloseBody = autocloseBody;
    }

    public boolean isUseAwsKMS() {
        return useAwsKMS;
    }

    /**
     * Whether to encrypt the uploaded objects with SSE-KMS (server-side encryption with AWS KMS keys), with the KMS key
     * of the awsKMSKeyId option. It applies to PutObject, multipart uploads (also in streaming upload mode) and the
     * copy of copyObject. Without awsKMSKeyId, S3 uses the AWS managed key aws/s3.
     */
    public void setUseAwsKMS(boolean useAwsKMS) {
        this.useAwsKMS = useAwsKMS;
    }

    public String getAwsKMSKeyId() {
        return awsKMSKeyId;
    }

    /**
     * The AWS KMS key (key ID, key ARN or alias) that encrypts the uploaded objects when useAwsKMS is true.
     */
    public void setAwsKMSKeyId(String awsKMSKeyId) {
        this.awsKMSKeyId = awsKMSKeyId;
    }

    public boolean isUseCustomerKey() {
        return useCustomerKey;
    }

    /**
     * Whether to use server-side encryption with a customer-provided key (SSE-C), the key of the customerKeyId,
     * customerKeyMD5 and customerAlgorithm options. The key is sent with the get of each consumed object, and by the
     * producer with PutObject, multipart uploads (also in streaming upload mode), getObject, getObjectRange, headObject
     * and copyObject (for the source and the copy). S3 needs the same key to read an object stored with it. Amazon S3
     * blocks SSE-C by default on the general purpose buckets created since April 2026 and rejects the uploads with a
     * 403 AccessDenied: allow it on the bucket first, with PutBucketEncryption and BlockedEncryptionTypes set to NONE.
     */
    public void setUseCustomerKey(boolean useCustomerKey) {
        this.useCustomerKey = useCustomerKey;
    }

    public String getCustomerKeyId() {
        return customerKeyId;
    }

    /**
     * The customer-provided key of SSE-C, used when useCustomerKey is true: the 256-bit key itself, base64-encoded, not
     * an ID. In an endpoint URI, use RAW() around it, as a base64 value can contain + and / characters.
     */
    public void setCustomerKeyId(String customerKeyId) {
        this.customerKeyId = customerKeyId;
    }

    public String getCustomerKeyMD5() {
        return customerKeyMD5;
    }

    /**
     * The base64-encoded 128-bit MD5 digest of the customer-provided key of customerKeyId, which S3 uses to check that
     * it received the key without error. Used when useCustomerKey is true.
     */
    public void setCustomerKeyMD5(String customerKeyMD5) {
        this.customerKeyMD5 = customerKeyMD5;
    }

    public String getCustomerAlgorithm() {
        return customerAlgorithm;
    }

    /**
     * The encryption algorithm of SSE-C, used when useCustomerKey is true. S3 supports only AES256.
     */
    public void setCustomerAlgorithm(String customerAlgorithm) {
        this.customerAlgorithm = customerAlgorithm;
    }

    public boolean isForcePathStyle() {
        return forcePathStyle;
    }

    /**
     * Whether the S3 client uses path-style requests, with the bucket name in the path of the URL
     * (https://s3.eu-west-1.amazonaws.com/mybucket/key), instead of virtual-hosted-style requests, with the bucket name
     * in the host name (https://mybucket.s3.eu-west-1.amazonaws.com/key). Many S3-compatible stores used with
     * uriEndpointOverride need it.
     */
    public void setForcePathStyle(boolean forcePathStyle) {
        this.forcePathStyle = forcePathStyle;
    }

    /**
     * Whether to load the credentials with the default credentials provider chain of the AWS SDK, which looks in system
     * properties, environment variables, the shared credentials and config files, and the container or instance role.
     * It takes precedence over the other credentials options.
     */
    public void setUseDefaultCredentialsProvider(Boolean useDefaultCredentialsProvider) {
        this.useDefaultCredentialsProvider = useDefaultCredentialsProvider;
    }

    public boolean isUseDefaultCredentialsProvider() {
        return useDefaultCredentialsProvider;
    }

    /**
     * Whether to load the credentials from a profile of the AWS shared credentials and config files, the one of the
     * profileCredentialsName option. It is not used when useDefaultCredentialsProvider is true, and it takes precedence
     * over the session and static credentials.
     */
    public void setUseProfileCredentialsProvider(boolean useProfileCredentialsProvider) {
        this.useProfileCredentialsProvider = useProfileCredentialsProvider;
    }

    public boolean isUseProfileCredentialsProvider() {
        return useProfileCredentialsProvider;
    }

    public boolean isUseSessionCredentials() {
        return useSessionCredentials;
    }

    /**
     * Whether to use temporary credentials made of the accessKey, secretKey and sessionToken options, for example those
     * of an assumed IAM role. It is not used when useDefaultCredentialsProvider or useProfileCredentialsProvider is
     * true.
     */
    public void setUseSessionCredentials(boolean useSessionCredentials) {
        this.useSessionCredentials = useSessionCredentials;
    }

    public boolean isAutoCreateBucket() {
        return autoCreateBucket;
    }

    /**
     * Whether to create the bucket (CreateBucket) when the endpoint starts and HeadBucket answers that it does not
     * exist. With moveAfterRead, the consumer also creates the destinationBucket. When false, a missing bucket is not
     * created, and the operations on it fail. Not used when fileName is set.
     */
    public void setAutoCreateBucket(boolean autoCreateBucket) {
        this.autoCreateBucket = autoCreateBucket;
    }

    public String getKeyName() {
        return keyName;
    }

    /**
     * The key of the object for the producer operations, used when the CamelAwsS3Key header is not set. It can be a
     * Simple expression, such as ${header.name}, evaluated for each message. In streaming upload mode it is required,
     * and the uploaded objects are named from it by the namingStrategy: the header and Simple expressions are not used
     * there.
     */
    public void setKeyName(String keyName) {
        this.keyName = keyName;
    }

    public boolean isOverrideEndpoint() {
        return overrideEndpoint;
    }

    /**
     * Whether the S3 client sends the requests to the URI of the uriEndpointOverride option instead of the S3 endpoint
     * of the region. It has no effect when uriEndpointOverride is not set.
     */
    public void setOverrideEndpoint(boolean overrideEndpoint) {
        this.overrideEndpoint = overrideEndpoint;
    }

    public String getUriEndpointOverride() {
        return uriEndpointOverride;
    }

    /**
     * The URI that the S3 client sends the requests to, for example http://localhost:9000 for a local S3-compatible
     * store. The client uses it only when overrideEndpoint is true, while the presigner of createDownloadLink and
     * createUploadLink uses it whenever it is set.
     */
    public void setUriEndpointOverride(String uriEndpointOverride) {
        this.uriEndpointOverride = uriEndpointOverride;
    }

    public boolean isPojoRequest() {
        return pojoRequest;
    }

    /**
     * Whether the producer operations take their request from the message body: the request of the AWS SDK for the
     * operation, such as a GetObjectRequest for getObject or a ListObjectsV2Request for listObjects. The upload (no
     * operation), listBuckets, headBucket, headObject, createDownloadLink and createUploadLink do not use it.
     */
    public void setPojoRequest(boolean pojoRequest) {
        this.pojoRequest = pojoRequest;
    }

    public boolean isTrustAllCertificates() {
        return trustAllCertificates;
    }

    /**
     * Whether the S3 client accepts any TLS certificate of the server without checking it. It applies whether or not
     * the endpoint is overridden. Use it only for tests, for example with a local emulator.
     */
    public void setTrustAllCertificates(boolean trustAllCertificates) {
        this.trustAllCertificates = trustAllCertificates;
    }

    public S3Presigner getAmazonS3Presigner() {
        return amazonS3Presigner;
    }

    /**
     * To use a custom software.amazon.awssdk.services.s3.presigner.S3Presigner for the createDownloadLink and
     * createUploadLink operations, which is autowired when the registry has a single one. When it is not set, the
     * producer creates a presigner for each link from the credentials, region, forcePathStyle and uriEndpointOverride
     * options, and closes it after use.
     */
    public void setAmazonS3Presigner(S3Presigner amazonS3Presigner) {
        this.amazonS3Presigner = amazonS3Presigner;
    }

    public boolean isStreamingUploadMode() {
        return streamingUploadMode;
    }

    /**
     * Whether the producer uploads the messages in streaming upload mode: it buffers the data of the messages and
     * writes it to objects with multipart uploads, one object for each batch. A batch is complete at batchMessageNumber
     * messages or batchSize bytes, when streamingUploadTimeout runs, or when the producer stops. The objects are named
     * from keyName by the namingStrategy. In this mode the operation option and the headers that name the key or the
     * bucket are not used.
     */
    public void setStreamingUploadMode(boolean streamingUploadMode) {
        this.streamingUploadMode = streamingUploadMode;
    }

    public int getBatchMessageNumber() {
        return batchMessageNumber;
    }

    /**
     * The number of messages after which a batch is complete in streaming upload mode: its object is uploaded, and the
     * next message starts a new object.
     */
    public void setBatchMessageNumber(int batchMessageNumber) {
        this.batchMessageNumber = batchMessageNumber;
    }

    public int getBatchSize() {
        return batchSize;
    }

    /**
     * The size in bytes after which a batch is complete in streaming upload mode: when the buffered data reaches it,
     * the object is uploaded and the next data starts a new object, so the data of a large message can be split between
     * two objects.
     */
    public void setBatchSize(int batchSize) {
        this.batchSize = batchSize;
    }

    public int getBufferSize() {
        return bufferSize;
    }

    /**
     * The number of bytes that the producer reads from the message body at a time in streaming upload mode, when
     * multiPartUpload is false (with multiPartUpload, it reads up to partSize bytes). The batchSize is checked after
     * each read.
     */
    public void setBufferSize(int bufferSize) {
        this.bufferSize = bufferSize;
    }

    public AWSS3NamingStrategyEnum getNamingStrategy() {
        return namingStrategy;
    }

    /**
     * How the objects of the batches are named from keyName in streaming upload mode: progressive adds a counter before
     * the extension (the first object is keyName itself, then name-1.ext, name-2.ext and so on), random adds a random
     * UUID, and timestamp adds the time the upload started, in milliseconds. Not used with timestampGroupingEnabled.
     */
    public void setNamingStrategy(AWSS3NamingStrategyEnum namingStrategy) {
        this.namingStrategy = namingStrategy;
    }

    public long getStreamingUploadTimeout() {
        return streamingUploadTimeout;
    }

    /**
     * The interval in milliseconds at which the producer completes the open uploads in streaming upload mode, whatever
     * their number of messages or size, so that buffered data does not wait for batchMessageNumber or batchSize. It is
     * a fixed interval, not counted from the last message. 0 turns it off.
     */
    public void setStreamingUploadTimeout(long streamingUploadTimeout) {
        this.streamingUploadTimeout = streamingUploadTimeout;
    }

    public AWSS3RestartingPolicyEnum getRestartingPolicy() {
        return restartingPolicy;
    }

    /**
     * Where the progressive namingStrategy starts counting when the producer starts in streaming upload mode: override
     * starts again from keyName, so the new objects replace the objects written before; lastPart finds the most
     * recently modified object whose key starts with keyName (without its extension) and continues after its number.
     * Only used with the progressive namingStrategy.
     */
    public void setRestartingPolicy(AWSS3RestartingPolicyEnum restartingPolicy) {
        this.restartingPolicy = restartingPolicy;
    }

    public boolean isUseSSES3() {
        return useSSES3;
    }

    /**
     * Whether to encrypt the uploaded objects with SSE-S3 (server-side encryption with Amazon S3 managed keys, AES256).
     * It applies to PutObject, multipart uploads (also in streaming upload mode) and the copy of copyObject.
     */
    public void setUseSSES3(boolean useSSES3) {
        this.useSSES3 = useSSES3;
    }

    public String getProfileCredentialsName() {
        return profileCredentialsName;
    }

    /**
     * The name of the profile in the AWS shared credentials and config files, used when useProfileCredentialsProvider
     * is true. If not set, the AWS SDK uses its default profile, which the AWS_PROFILE environment variable can change.
     */
    public void setProfileCredentialsName(String profileCredentialsName) {
        this.profileCredentialsName = profileCredentialsName;
    }

    public boolean isConditionalWritesEnabled() {
        return conditionalWritesEnabled;
    }

    /**
     * Whether an upload stores the object only if no object with its key exists in the bucket yet: the producer sends
     * If-None-Match: * with PutObject and with CompleteMultipartUpload, and S3 rejects the upload with the status 412
     * (Precondition Failed) when the key exists. Not used by copyObject, nor in streaming upload mode.
     */
    public void setConditionalWritesEnabled(boolean conditionalWritesEnabled) {
        this.conditionalWritesEnabled = conditionalWritesEnabled;
    }

    public boolean isTimestampGroupingEnabled() {
        return timestampGroupingEnabled;
    }

    /**
     * Whether in streaming upload mode the producer writes the messages to one object for each time window of
     * timestampWindowSizeMillis, by the timestamp in the timestampHeaderName header, instead of naming the objects by
     * the namingStrategy. The objects are named from keyName and the window in UTC, for example
     * name_20240101_0800_0800-0805.txt. Only used in streaming upload mode.
     */
    public void setTimestampGroupingEnabled(boolean timestampGroupingEnabled) {
        this.timestampGroupingEnabled = timestampGroupingEnabled;
    }

    public long getTimestampWindowSizeMillis() {
        return timestampWindowSizeMillis;
    }

    /**
     * The length in milliseconds of the time windows of timestampGroupingEnabled. The windows start at multiples of it
     * since the epoch: 300000 (5 minutes) gives the windows 08:00-08:05, 08:05-08:10 and so on.
     */
    public void setTimestampWindowSizeMillis(long timestampWindowSizeMillis) {
        this.timestampWindowSizeMillis = timestampWindowSizeMillis;
    }

    public String getTimestampHeaderName() {
        return timestampHeaderName;
    }

    /**
     * The name of the header with the timestamp of each message for timestampGroupingEnabled: a Long or a String of
     * milliseconds since the epoch, or a java.util.Date. A message without a valid timestamp goes to the window of the
     * current time.
     */
    public void setTimestampHeaderName(String timestampHeaderName) {
        this.timestampHeaderName = timestampHeaderName;
    }

    public AWS2S3Configuration copy() {
        try {
            return (AWS2S3Configuration) super.clone();
        } catch (CloneNotSupportedException e) {
            throw new RuntimeCamelException(e);
        }
    }
}
