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
package org.apache.camel.component.aws2.polly;

import org.apache.camel.RuntimeCamelException;
import org.apache.camel.component.aws.common.AwsCommonConfiguration;
import org.apache.camel.spi.Metadata;
import org.apache.camel.spi.UriParam;
import org.apache.camel.spi.UriParams;
import org.apache.camel.spi.UriPath;
import software.amazon.awssdk.core.Protocol;
import software.amazon.awssdk.services.polly.PollyClient;
import software.amazon.awssdk.services.polly.model.Engine;
import software.amazon.awssdk.services.polly.model.OutputFormat;
import software.amazon.awssdk.services.polly.model.TextType;
import software.amazon.awssdk.services.polly.model.VoiceId;

@UriParams
public class Polly2Configuration implements Cloneable, AwsCommonConfiguration {

    @UriPath(description = "A logical name of the endpoint, which you choose freely. The producer does not use it: the"
                           + " operation and its input are given by the options, the headers and the body.")
    @Metadata(required = true)
    private String label;
    @UriParam(label = "advanced",
              description = "To use a custom software.amazon.awssdk.services.polly.PollyClient, which is autowired when"
                            + " the registry has a single one. When this option is set, the credentials, region, proxy,"
                            + " endpoint override and trustAllCertificates options are not used. The endpoint does not"
                            + " close a client that is set or autowired.")
    @Metadata(autowired = true)
    private PollyClient pollyClient;
    @UriParam(label = "security", security = "secret",
              description = "The access key ID of the AWS credentials, used together with the secretKey option. The"
                            + " endpoint requires it, unless pollyClient is set or useDefaultCredentialsProvider or"
                            + " useProfileCredentialsProvider is true. It is also required when useSessionCredentials"
                            + " is true.")
    private String accessKey;
    @UriParam(label = "security", security = "secret",
              description = "The secret access key of the AWS credentials, used together with the accessKey option. The"
                            + " endpoint requires it, unless pollyClient is set or useDefaultCredentialsProvider or"
                            + " useProfileCredentialsProvider is true. It is also required when useSessionCredentials"
                            + " is true.")
    private String secretKey;
    @UriParam(label = "security", security = "secret",
              description = "The session token of temporary AWS credentials, for example of an assumed IAM role. It is"
                            + " used only when useSessionCredentials is true, together with the accessKey and secretKey"
                            + " options. All three are then required: if one of the three is missing, creating the"
                            + " client fails.")
    private String sessionToken;
    @UriParam(defaultValue = "synthesizeSpeech",
              description = "The operation that the producer performs. The CamelAwsPollyOperation header replaces this"
                            + " option.")
    @Metadata(required = true)
    private Polly2Operations operation = Polly2Operations.synthesizeSpeech;
    @UriParam(label = "proxy", enums = "HTTP,HTTPS", defaultValue = "HTTPS",
              description = "The protocol that the HTTP client of Amazon Polly uses to connect to the proxy. It is used"
                            + " only when the proxyHost and proxyPort options are set.")
    private Protocol proxyProtocol = Protocol.HTTPS;
    @UriParam(label = "proxy",
              description = "The host name of the proxy that the HTTP client of Amazon Polly connects through. The proxy"
                            + " is used only when the proxyPort option is set too.")
    private String proxyHost;
    @UriParam(label = "proxy",
              description = "The port of the proxy that the HTTP client of Amazon Polly connects through. The proxy is"
                            + " used only when the proxyHost option is set too.")
    private Integer proxyPort;
    @UriParam(enums = "ap-south-2,ap-south-1,eu-south-1,eu-south-2,us-gov-east-1,me-central-1,il-central-1,ca-central-1,eu-central-1,us-iso-west-1,eu-central-2,eu-isoe-west-1,us-west-1,us-west-2,af-south-1,eu-north-1,eu-west-3,eu-west-2,eu-west-1,ap-northeast-3,ap-northeast-2,ap-northeast-1,me-south-1,sa-east-1,ap-east-1,cn-north-1,ca-west-1,us-gov-west-1,ap-southeast-1,ap-southeast-2,us-iso-east-1,ap-southeast-3,ap-southeast-4,us-east-1,us-east-2,cn-northwest-1,us-isob-east-1,aws-global,aws-cn-global,aws-us-gov-global,aws-iso-global,aws-iso-b-global",
              description = "The AWS region of Amazon Polly, as a region ID such as eu-west-1, which is the value of"
                            + " Region.EU_WEST_1.id(). If not set, the default region provider chain of the AWS SDK is"
                            + " used. Lexicons and speech synthesis tasks are kept per region, and Amazon Polly is not"
                            + " available in every region.")
    private String region;
    @UriParam(description = "The ID of the voice that speaks the text, such as Joanna or Matthew, for synthesizeSpeech"
                            + " and startSpeechSynthesisTask, which fail when neither this option nor the"
                            + " CamelAwsPollyVoiceId header is set. The voice must support the engine of the request:"
                            + " describeVoices lists the voices and their engines. The header is used only when this"
                            + " option is not set, and neither is used when pojoRequest is true.")
    private VoiceId voiceId;
    @UriParam(description = "The format of the output of synthesizeSpeech and startSpeechSynthesisTask: mp3, ogg_vorbis,"
                            + " ogg_opus, pcm (signed 16-bit, mono, little-endian), mulaw or alaw for audio, or json for"
                            + " speech marks. The component cannot set the speech mark types that json needs, so use a"
                            + " request of the AWS SDK with pojoRequest=true for speech marks. When neither this option"
                            + " nor the CamelAwsPollyOutputFormat header is set, mp3 is used. The header is used only when"
                            + " this option is not set, and neither is used when pojoRequest is true.")
    private OutputFormat outputFormat;
    @UriParam(description = "Whether the text of the body is plain text (text) or SSML (ssml), for synthesizeSpeech and"
                            + " startSpeechSynthesisTask. SSML must be valid, well-formed SSML in a speak element. When"
                            + " neither this option nor the CamelAwsPollyTextType header is set, text is used. The header"
                            + " is used only when this option is not set, and neither is used when pojoRequest is true.")
    private TextType textType;
    @UriParam(description = "The engine that synthesizes the speech: standard, neural, long-form or generative. The voice"
                            + " must support it. For synthesizeSpeech and startSpeechSynthesisTask, Amazon Polly uses"
                            + " the standard engine when neither this option nor the CamelAwsPollyEngine header is set;"
                            + " for describeVoices it only lists the voices that support this engine. The header is used"
                            + " only when this option is not set, and neither is used when pojoRequest is true.")
    private Engine engine;
    @UriParam(description = "The sample rate of the audio in Hz, as a string, for synthesizeSpeech and"
                            + " startSpeechSynthesisTask: 8000, 16000, 22050 or 24000 for mp3 and ogg_vorbis (also 44100"
                            + " and 48000 for synthesizeSpeech), 8000 or 16000 for pcm, 48000 for ogg_opus and 8000 for"
                            + " mulaw and alaw. If not set, Amazon Polly uses 22050 for the standard engine and 24000 for"
                            + " the other engines with mp3 and ogg_vorbis, and 16000 with pcm. The"
                            + " CamelAwsPollySampleRate header is used only when this option is not set, and neither is"
                            + " used when pojoRequest is true.")
    private String sampleRate;
    @UriParam(description = "A language code such as en-US or hi-IN. For synthesizeSpeech and startSpeechSynthesisTask,"
                            + " it selects the language of a bilingual voice, such as Aditi for en-IN or hi-IN, and if not"
                            + " set the voice speaks its default language; for describeVoices, it only lists the voices of"
                            + " this language. The CamelAwsPollyLanguageCode header is used only when this option is not"
                            + " set, and neither is used when pojoRequest is true.")
    private String languageCode;
    @UriParam(description = "A comma-separated list of up to 5 names of pronunciation lexicons, stored with putLexicon,"
                            + " that Amazon Polly applies during synthesizeSpeech and startSpeechSynthesisTask. A lexicon"
                            + " applies only when its language is the language of the voice. The"
                            + " CamelAwsPollyLexiconNames header is used only when this option is not set, and neither is"
                            + " used when pojoRequest is true.")
    private String lexiconNames;
    @UriParam(description = "The name of the pronunciation lexicon for getLexicon, putLexicon and deleteLexicon, which"
                            + " fail when neither this option nor the CamelAwsPollyLexiconName header is set. The name is a"
                            + " case-sensitive alphanumeric string of up to 20 characters. The header is used only when"
                            + " this option is not set, and neither is used when pojoRequest is true.")
    private String lexiconName;
    @UriParam(description = "The pronunciation lexicon that putLexicon stores, as a PLS (Pronunciation Lexicon"
                            + " Specification) XML document. A lexicon with the same name in the region is replaced. When"
                            + " neither this option nor the CamelAwsPollyLexiconContent header is set, the body is used."
                            + " It is not used when pojoRequest is true.")
    private String lexiconContent;
    @UriParam(description = "The ID of the speech synthesis task to get with getSpeechSynthesisTask, which fails when"
                            + " neither this option nor the CamelAwsPollyTaskId header is set. startSpeechSynthesisTask"
                            + " sets that header, but this option, when set, is used instead of it. Amazon Polly keeps a"
                            + " task for 72 hours. It is not used when pojoRequest is true.")
    private String taskId;
    @UriParam(description = "The name of the Amazon S3 bucket in which startSpeechSynthesisTask stores the output file,"
                            + " which fails when neither this option nor the CamelAwsPollyS3Bucket header is set. The"
                            + " header is used only when this option is not set, and neither is used when pojoRequest is"
                            + " true.")
    private String s3Bucket;
    @UriParam(description = "The prefix of the Amazon S3 key of the output file of startSpeechSynthesisTask, to which"
                            + " Amazon Polly adds the task ID and the file extension: the output URI of the returned task gives"
                            + " the full location. The CamelAwsPollyS3KeyPrefix"
                            + " header is used only when this option is not set, and neither is used when pojoRequest is"
                            + " true.")
    private String s3KeyPrefix;
    @UriParam(description = "The ARN of the Amazon SNS topic to which Amazon Polly sends the status notifications of a"
                            + " task of startSpeechSynthesisTask. If not set, no notification is sent. The"
                            + " CamelAwsPollySnsTopicArn header is used only when this option is not set, and neither is"
                            + " used when pojoRequest is true.")
    private String snsTopicArn;
    @UriParam(description = "Whether the body is the request of the AWS SDK for the operation, such as a"
                            + " SynthesizeSpeechRequest for synthesizeSpeech. If true, the producer sends that request as"
                            + " it is, without the options and headers of the operation, and a body of another type fails."
                            + " Use it for the request fields that the component does not set, such as the speech mark"
                            + " types. If false, the producer builds the request from the options, the headers and the"
                            + " body.")
    private boolean pojoRequest;
    @UriParam(label = "security", security = "insecure:ssl",
              description = "Whether the HTTP client of Amazon Polly trusts every TLS certificate without checking it. It"
                            + " applies to any endpoint, not only to an overridden one, so use it only for testing, for"
                            + " example against a local emulator.")
    private boolean trustAllCertificates;
    @UriParam(description = "Whether to send the requests to the URI of the uriEndpointOverride option instead of the"
                            + " endpoint of the region. It has no effect when uriEndpointOverride is not set.")
    private boolean overrideEndpoint;
    @UriParam(description = "The URI of the endpoint to use instead of the endpoint of the region, for example"
                            + " http://localhost:4566 for a local emulator. It is used only when overrideEndpoint is true.")
    private String uriEndpointOverride;
    @UriParam(label = "security",
              description = "Whether to load the credentials with the default credentials provider chain of the AWS SDK,"
                            + " which looks in system properties, environment variables, the shared credentials and config"
                            + " files, and the container or instance role. It takes precedence over the other credentials"
                            + " options.")
    private boolean useDefaultCredentialsProvider;
    @UriParam(label = "security",
              description = "Whether to load the credentials from a profile of the AWS shared credentials and config files,"
                            + " the one of the profileCredentialsName option. It is not used when useDefaultCredentialsProvider"
                            + " is true, and it takes precedence over the session and static credentials.")
    private boolean useProfileCredentialsProvider;
    @UriParam(label = "security",
              description = "Whether to use temporary credentials made of the accessKey, secretKey and sessionToken options,"
                            + " for example those of an assumed IAM role. It is not used when useDefaultCredentialsProvider or"
                            + " useProfileCredentialsProvider is true.")
    private boolean useSessionCredentials;
    @UriParam(label = "security",
              description = "The name of the profile in the AWS shared credentials and config files, used when"
                            + " useProfileCredentialsProvider is true. If not set, the AWS SDK uses its default profile, which"
                            + " the AWS_PROFILE environment variable can change.")
    private String profileCredentialsName;

    public PollyClient getPollyClient() {
        return pollyClient;
    }

    /**
     * To use a custom software.amazon.awssdk.services.polly.PollyClient, which is autowired when the registry has a
     * single one. When this option is set, the credentials, region, proxy, endpoint override and trustAllCertificates
     * options are not used. The endpoint does not close a client that is set or autowired.
     */
    public void setPollyClient(PollyClient pollyClient) {
        this.pollyClient = pollyClient;
    }

    public String getAccessKey() {
        return accessKey;
    }

    /**
     * The access key ID of the AWS credentials, used together with the secretKey option. The endpoint requires it,
     * unless pollyClient is set or useDefaultCredentialsProvider or useProfileCredentialsProvider is true. It is also
     * required when useSessionCredentials is true.
     */
    public void setAccessKey(String accessKey) {
        this.accessKey = accessKey;
    }

    public String getSecretKey() {
        return secretKey;
    }

    /**
     * The secret access key of the AWS credentials, used together with the accessKey option. The endpoint requires it,
     * unless pollyClient is set or useDefaultCredentialsProvider or useProfileCredentialsProvider is true. It is also
     * required when useSessionCredentials is true.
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

    public Polly2Operations getOperation() {
        return operation;
    }

    /**
     * The operation that the producer performs. The CamelAwsPollyOperation header replaces this option.
     */
    public void setOperation(Polly2Operations operation) {
        this.operation = operation;
    }

    public Protocol getProxyProtocol() {
        return proxyProtocol;
    }

    /**
     * The protocol that the HTTP client of Amazon Polly uses to connect to the proxy. It is used only when the
     * proxyHost and proxyPort options are set.
     */
    public void setProxyProtocol(Protocol proxyProtocol) {
        this.proxyProtocol = proxyProtocol;
    }

    public String getProxyHost() {
        return proxyHost;
    }

    /**
     * The host name of the proxy that the HTTP client of Amazon Polly connects through. The proxy is used only when the
     * proxyPort option is set too.
     */
    public void setProxyHost(String proxyHost) {
        this.proxyHost = proxyHost;
    }

    public Integer getProxyPort() {
        return proxyPort;
    }

    /**
     * The port of the proxy that the HTTP client of Amazon Polly connects through. The proxy is used only when the
     * proxyHost option is set too.
     */
    public void setProxyPort(Integer proxyPort) {
        this.proxyPort = proxyPort;
    }

    public String getRegion() {
        return region;
    }

    /**
     * The AWS region of Amazon Polly, as a region ID such as eu-west-1, which is the value of Region.EU_WEST_1.id(). If
     * not set, the default region provider chain of the AWS SDK is used. Lexicons and speech synthesis tasks are kept
     * per region, and Amazon Polly is not available in every region.
     */
    public void setRegion(String region) {
        this.region = region;
    }

    public VoiceId getVoiceId() {
        return voiceId;
    }

    /**
     * The ID of the voice that speaks the text, such as Joanna or Matthew, for synthesizeSpeech and
     * startSpeechSynthesisTask, which fail when neither this option nor the CamelAwsPollyVoiceId header is set. The
     * voice must support the engine of the request: describeVoices lists the voices and their engines. The header is
     * used only when this option is not set, and neither is used when pojoRequest is true.
     */
    public void setVoiceId(VoiceId voiceId) {
        this.voiceId = voiceId;
    }

    public OutputFormat getOutputFormat() {
        return outputFormat;
    }

    /**
     * The format of the output of synthesizeSpeech and startSpeechSynthesisTask: mp3, ogg_vorbis, ogg_opus, pcm (signed
     * 16-bit, mono, little-endian), mulaw or alaw for audio, or json for speech marks. The component cannot set the
     * speech mark types that json needs, so use a request of the AWS SDK with pojoRequest=true for speech marks. When
     * neither this option nor the CamelAwsPollyOutputFormat header is set, mp3 is used. The header is used only when
     * this option is not set, and neither is used when pojoRequest is true.
     */
    public void setOutputFormat(OutputFormat outputFormat) {
        this.outputFormat = outputFormat;
    }

    public TextType getTextType() {
        return textType;
    }

    /**
     * Whether the text of the body is plain text (text) or SSML (ssml), for synthesizeSpeech and
     * startSpeechSynthesisTask. SSML must be valid, well-formed SSML in a speak element. When neither this option nor
     * the CamelAwsPollyTextType header is set, text is used. The header is used only when this option is not set, and
     * neither is used when pojoRequest is true.
     */
    public void setTextType(TextType textType) {
        this.textType = textType;
    }

    public Engine getEngine() {
        return engine;
    }

    /**
     * The engine that synthesizes the speech: standard, neural, long-form or generative. The voice must support it. For
     * synthesizeSpeech and startSpeechSynthesisTask, Amazon Polly uses the standard engine when neither this option nor
     * the CamelAwsPollyEngine header is set; for describeVoices it only lists the voices that support this engine. The
     * header is used only when this option is not set, and neither is used when pojoRequest is true.
     */
    public void setEngine(Engine engine) {
        this.engine = engine;
    }

    public String getSampleRate() {
        return sampleRate;
    }

    /**
     * The sample rate of the audio in Hz, as a string, for synthesizeSpeech and startSpeechSynthesisTask: 8000, 16000,
     * 22050 or 24000 for mp3 and ogg_vorbis (also 44100 and 48000 for synthesizeSpeech), 8000 or 16000 for pcm, 48000
     * for ogg_opus and 8000 for mulaw and alaw. If not set, Amazon Polly uses 22050 for the standard engine and 24000
     * for the other engines with mp3 and ogg_vorbis, and 16000 with pcm. The CamelAwsPollySampleRate header is used
     * only when this option is not set, and neither is used when pojoRequest is true.
     */
    public void setSampleRate(String sampleRate) {
        this.sampleRate = sampleRate;
    }

    public String getLanguageCode() {
        return languageCode;
    }

    /**
     * A language code such as en-US or hi-IN. For synthesizeSpeech and startSpeechSynthesisTask, it selects the
     * language of a bilingual voice, such as Aditi for en-IN or hi-IN, and if not set the voice speaks its default
     * language; for describeVoices, it only lists the voices of this language. The CamelAwsPollyLanguageCode header is
     * used only when this option is not set, and neither is used when pojoRequest is true.
     */
    public void setLanguageCode(String languageCode) {
        this.languageCode = languageCode;
    }

    public String getLexiconNames() {
        return lexiconNames;
    }

    /**
     * A comma-separated list of up to 5 names of pronunciation lexicons, stored with putLexicon, that Amazon Polly
     * applies during synthesizeSpeech and startSpeechSynthesisTask. A lexicon applies only when its language is the
     * language of the voice. The CamelAwsPollyLexiconNames header is used only when this option is not set, and neither
     * is used when pojoRequest is true.
     */
    public void setLexiconNames(String lexiconNames) {
        this.lexiconNames = lexiconNames;
    }

    public String getLexiconName() {
        return lexiconName;
    }

    /**
     * The name of the pronunciation lexicon for getLexicon, putLexicon and deleteLexicon, which fail when neither this
     * option nor the CamelAwsPollyLexiconName header is set. The name is a case-sensitive alphanumeric string of up to
     * 20 characters. The header is used only when this option is not set, and neither is used when pojoRequest is true.
     */
    public void setLexiconName(String lexiconName) {
        this.lexiconName = lexiconName;
    }

    public String getLexiconContent() {
        return lexiconContent;
    }

    /**
     * The pronunciation lexicon that putLexicon stores, as a PLS (Pronunciation Lexicon Specification) XML document. A
     * lexicon with the same name in the region is replaced. When neither this option nor the
     * CamelAwsPollyLexiconContent header is set, the body is used. It is not used when pojoRequest is true.
     */
    public void setLexiconContent(String lexiconContent) {
        this.lexiconContent = lexiconContent;
    }

    public String getTaskId() {
        return taskId;
    }

    /**
     * The ID of the speech synthesis task to get with getSpeechSynthesisTask, which fails when neither this option nor
     * the CamelAwsPollyTaskId header is set. startSpeechSynthesisTask sets that header, but this option, when set, is
     * used instead of it. Amazon Polly keeps a task for 72 hours. It is not used when pojoRequest is true.
     */
    public void setTaskId(String taskId) {
        this.taskId = taskId;
    }

    public String getS3Bucket() {
        return s3Bucket;
    }

    /**
     * The name of the Amazon S3 bucket in which startSpeechSynthesisTask stores the output file, which fails when
     * neither this option nor the CamelAwsPollyS3Bucket header is set. The header is used only when this option is not
     * set, and neither is used when pojoRequest is true.
     */
    public void setS3Bucket(String s3Bucket) {
        this.s3Bucket = s3Bucket;
    }

    public String getS3KeyPrefix() {
        return s3KeyPrefix;
    }

    /**
     * The prefix of the Amazon S3 key of the output file of startSpeechSynthesisTask, to which Amazon Polly adds the
     * task ID and the file extension: the output URI of the returned task gives the full location. The
     * CamelAwsPollyS3KeyPrefix header is used only when this option is not set, and neither is used when pojoRequest is
     * true.
     */
    public void setS3KeyPrefix(String s3KeyPrefix) {
        this.s3KeyPrefix = s3KeyPrefix;
    }

    public String getSnsTopicArn() {
        return snsTopicArn;
    }

    /**
     * The ARN of the Amazon SNS topic to which Amazon Polly sends the status notifications of a task of
     * startSpeechSynthesisTask. If not set, no notification is sent. The CamelAwsPollySnsTopicArn header is used only
     * when this option is not set, and neither is used when pojoRequest is true.
     */
    public void setSnsTopicArn(String snsTopicArn) {
        this.snsTopicArn = snsTopicArn;
    }

    public boolean isPojoRequest() {
        return pojoRequest;
    }

    /**
     * Whether the body is the request of the AWS SDK for the operation, such as a SynthesizeSpeechRequest for
     * synthesizeSpeech. If true, the producer sends that request as it is, without the options and headers of the
     * operation, and a body of another type fails. Use it for the request fields that the component does not set, such
     * as the speech mark types. If false, the producer builds the request from the options, the headers and the body.
     */
    public void setPojoRequest(boolean pojoRequest) {
        this.pojoRequest = pojoRequest;
    }

    public boolean isTrustAllCertificates() {
        return trustAllCertificates;
    }

    /**
     * Whether the HTTP client of Amazon Polly trusts every TLS certificate without checking it. It applies to any
     * endpoint, not only to an overridden one, so use it only for testing, for example against a local emulator.
     */
    public void setTrustAllCertificates(boolean trustAllCertificates) {
        this.trustAllCertificates = trustAllCertificates;
    }

    public boolean isOverrideEndpoint() {
        return overrideEndpoint;
    }

    /**
     * Whether to send the requests to the URI of the uriEndpointOverride option instead of the endpoint of the region.
     * It has no effect when uriEndpointOverride is not set.
     */
    public void setOverrideEndpoint(boolean overrideEndpoint) {
        this.overrideEndpoint = overrideEndpoint;
    }

    public String getUriEndpointOverride() {
        return uriEndpointOverride;
    }

    /**
     * The URI of the endpoint to use instead of the endpoint of the region, for example http://localhost:4566 for a
     * local emulator. It is used only when overrideEndpoint is true.
     */
    public void setUriEndpointOverride(String uriEndpointOverride) {
        this.uriEndpointOverride = uriEndpointOverride;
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

    public boolean isUseProfileCredentialsProvider() {
        return useProfileCredentialsProvider;
    }

    /**
     * Whether to load the credentials from a profile of the AWS shared credentials and config files, the one of the
     * profileCredentialsName option. It is not used when useDefaultCredentialsProvider is true, and it takes precedence
     * over the session and static credentials.
     */
    public void setUseProfileCredentialsProvider(boolean useProfileCredentialsProvider) {
        this.useProfileCredentialsProvider = useProfileCredentialsProvider;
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
    // *************************************************
    //
    // *************************************************

    public Polly2Configuration copy() {
        try {
            return (Polly2Configuration) super.clone();
        } catch (CloneNotSupportedException e) {
            throw new RuntimeCamelException(e);
        }
    }
}
