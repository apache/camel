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
package org.apache.camel.component.huaweicloud.frs;

import com.huaweicloud.sdk.frs.v2.FrsClient;
import org.apache.camel.Category;
import org.apache.camel.Consumer;
import org.apache.camel.Processor;
import org.apache.camel.Producer;
import org.apache.camel.component.huaweicloud.common.models.ServiceKeys;
import org.apache.camel.spi.BodyType;
import org.apache.camel.spi.BodyType.Carrier;
import org.apache.camel.spi.BodyTypes;
import org.apache.camel.spi.Metadata;
import org.apache.camel.spi.UriEndpoint;
import org.apache.camel.spi.UriParam;
import org.apache.camel.spi.UriPath;
import org.apache.camel.support.DefaultEndpoint;

/**
 * Detect faces in images, compare the faces in two images and check the liveness of a person in a video with Huawei
 * Cloud Face Recognition Service (FRS).
 */
@UriEndpoint(firstVersion = "3.15.0", scheme = "hwcloud-frs", title = "Huawei Cloud Face Recognition Service (FRS)",
             syntax = "hwcloud-frs:operation",
             category = { Category.CLOUD, Category.MESSAGING }, producerOnly = true)
@BodyTypes(producerIn = @BodyType(value = Carrier.ANY,
                                  description = "Not used, not even for the image: the image comes from the options or the"
                                                + " exchange properties as base64 (CamelHwCloudFrsImageBase64), a URL"
                                                + " (CamelHwCloudFrsImageUrl) or a local file path (CamelHwCloudFrsImageFilePath),"
                                                + " the second image of faceVerification from the CamelHwCloudFrsAnotherImage"
                                                + " properties, and the video of faceLiveDetection from the CamelHwCloudFrsVideo"
                                                + " properties"),
           producerOut = @BodyType(value = Carrier.POJO,
                                   description = "The response of the Huawei Cloud SDK for the operation and the source of the"
                                                 + " image, such as the DetectFaceByBase64Response of faceDetection with base64,"
                                                 + " which holds the faces found"))
public class FaceRecognitionEndpoint extends DefaultEndpoint {
    @UriPath(description = "The operation that the producer performs: faceDetection to detect the faces in an image,"
                           + " faceVerification to compare the faces in two images and tell how similar they are, or"
                           + " faceLiveDetection to tell whether the person in a video is live, by comparing the actions in the"
                           + " video with the actions option.",
             displayName = "Operation name", label = "producer")
    @Metadata(required = true)
    private String operation;

    @UriParam(description = "The access key and secret key as an"
                            + " org.apache.camel.component.huaweicloud.common.models.ServiceKeys. Its accessKey and its"
                            + " secretKey are each used when the option of the same name is not set.",
              displayName = "Service Configuration", security = "secret")
    @Metadata(required = false)
    private ServiceKeys serviceKeys;

    @UriParam(description = "The access key ID (AK) of the Huawei Cloud account, which signs the requests to FRS. If not set,"
                            + " the accessKey of the serviceKeys option is used.",
              displayName = "Account access key (AK)", security = "secret")
    @Metadata(required = true)
    private String accessKey;

    @UriParam(description = "The secret access key (SK) of the Huawei Cloud account, which signs the requests to FRS. If not"
                            + " set, the secretKey of the serviceKeys option is used.",
              displayName = "Account secret key (SK)", security = "secret")
    @Metadata(required = true)
    private String secretKey;

    @UriParam(description = "The ID of the Huawei Cloud project that the requests to FRS are made in.",
              displayName = "Project ID")
    @Metadata(required = true)
    private String projectId;

    @UriParam(description = "The host name or IP address of the proxy server for the requests to FRS. If not set, no proxy"
                            + " is used.",
              displayName = "Proxy server host")
    @Metadata(required = false)
    private String proxyHost;

    @UriParam(description = "The port of the proxy server. It is used only when the proxyHost option is set.",
              displayName = "Proxy server port")
    @Metadata(required = false)
    private int proxyPort;

    @UriParam(description = "The user name for the authentication with the proxy server. It is used only when the proxyHost"
                            + " option is set.",
              displayName = "Proxy user", security = "secret")
    @Metadata(required = false)
    private String proxyUser;

    @UriParam(description = "The password for the authentication with the proxy server. It is used only when the proxyHost"
                            + " and proxyUser options are set.",
              displayName = "Proxy password", security = "secret")
    @Metadata(required = false)
    private String proxyPassword;

    @UriParam(description = "Whether to skip the verification of the TLS certificate of FRS. This is unsafe, and meant for"
                            + " testing only.",
              displayName = "SSL Verification Ignored",
              defaultValue = "false", label = "security", security = "insecure:ssl")
    @Metadata(required = false)
    private boolean ignoreSslVerification;

    @UriParam(description = "The region ID of FRS, for example cn-north-4. If the endpoint option is not set, the producer"
                            + " looks up the endpoint of this region in the Huawei Cloud SDK, which knows cn-north-1,"
                            + " cn-north-4, cn-south-1, cn-east-3, ap-southeast-1 and ap-southeast-2, and fails for any other"
                            + " region.",
              displayName = "Service region")
    @Metadata(required = true)
    private String region;

    @UriParam(description = "The URL of FRS, for example https://face.cn-north-4.myhuaweicloud.com. If set, the region option"
                            + " is not used.",
              displayName = "Service endpoint")
    @Metadata(required = false)
    private String endpoint;

    @UriParam(description = "The image for faceDetection, or the first image for faceVerification, as a Base64 string: JPG,"
                            + " JPEG, BMP or PNG, at most 8 MB after Base64 encoding. The CamelHwCloudFrsImageBase64 exchange"
                            + " property replaces this option. Set one of imageBase64, imageUrl and imageFilePath; if several"
                            + " are set, imageBase64 is used first, then imageUrl, then imageFilePath.",
              displayName = "Image in Base64")
    @Metadata(required = false)
    private String imageBase64;

    @UriParam(description = "The URL of the image for faceDetection, or of the first image for faceVerification: an object in"
                            + " an Object Storage Service (OBS) bucket of Huawei Cloud that FRS has permission to read. The"
                            + " CamelHwCloudFrsImageUrl exchange property replaces this option. It is used only when no"
                            + " Base64 image is set.",
              displayName = "Image Url")
    @Metadata(required = false)
    private String imageUrl;

    @UriParam(description = "The path of the local image file for faceDetection, or of the first image for faceVerification,"
                            + " which the producer uploads to FRS: at most 8 MB, and less than 1 MB is recommended. The"
                            + " CamelHwCloudFrsImageFilePath exchange property replaces this option. It is used only when no"
                            + " Base64 image and no image URL are set.",
              displayName = "Image File Path")
    @Metadata(required = false)
    private String imageFilePath;

    @UriParam(description = "The second image for faceVerification, as a Base64 string: JPG, JPEG, BMP or PNG, at most 8 MB"
                            + " after Base64 encoding. The CamelHwCloudFrsAnotherImageBase64 exchange property replaces this"
                            + " option. The producer sends Base64 images only when both this and the first image"
                            + " (imageBase64) are set.",
              displayName = "Another Image in Base64")
    @Metadata(required = false)
    private String anotherImageBase64;

    @UriParam(description = "The URL of the second image for faceVerification: an object in an Object Storage Service (OBS)"
                            + " bucket of Huawei Cloud that FRS has permission to read. The CamelHwCloudFrsAnotherImageUrl"
                            + " exchange property replaces this option. The producer sends image URLs only when both this and"
                            + " the first image (imageUrl) are set, and the two images are not both set as Base64.",
              displayName = "Another Image Url")
    @Metadata(required = false)
    private String anotherImageUrl;

    @UriParam(description = "The path of the local file of the second image for faceVerification, which the producer uploads"
                            + " to FRS: at most 8 MB, and less than 1 MB is recommended. The"
                            + " CamelHwCloudFrsAnotherImageFilePath exchange property replaces this option. The producer"
                            + " uploads image files only when both this and the first image (imageFilePath) are set, and the"
                            + " two images are not both set as Base64 or as URLs.",
              displayName = "Another Image File Path")
    @Metadata(required = false)
    private String anotherImageFilePath;

    @UriParam(description = "The video for faceLiveDetection as a Base64 string: at most 8 MB after Base64 encoding (200 KB"
                            + " to 2 MB is recommended), 1 to 15 seconds long, in MP4, AVI, FLV, WEBM, ASF or MOV format. The"
                            + " CamelHwCloudFrsVideoBase64 exchange property replaces this option. Set one of videoBase64,"
                            + " videoUrl and videoFilePath; if several are set, videoBase64 is used first, then videoUrl, then"
                            + " videoFilePath.",
              displayName = "Video in Base64")
    @Metadata(required = false)
    private String videoBase64;

    @UriParam(description = "The URL of the video for faceLiveDetection: an object in an Object Storage Service (OBS) bucket"
                            + " of Huawei Cloud that FRS has permission to read. The video is 1 to 15 seconds long, in MP4,"
                            + " AVI, FLV, WEBM, ASF or MOV format. The CamelHwCloudFrsVideoUrl exchange property replaces"
                            + " this option. It is used only when no Base64 video is set.",
              displayName = "Video Url")
    @Metadata(required = false)
    private String videoUrl;

    @UriParam(description = "The path of the local video file for faceLiveDetection, which the producer uploads to FRS: at"
                            + " most 8 MB (200 KB to 2 MB is recommended), 1 to 15 seconds long, in MP4, AVI, FLV, WEBM, ASF"
                            + " or MOV format. The CamelHwCloudFrsVideoFilePath exchange property replaces this option. It is"
                            + " used only when no Base64 video and no video URL are set.",
              displayName = "Video File Path")
    @Metadata(required = false)
    private String videoFilePath;

    @UriParam(description = "The action list for faceLiveDetection: the codes of the actions that the person performs in the"
                            + " video, in order and separated by commas, for example 1,3,2. The codes are 1 (turn the face to"
                            + " the left), 2 (turn the face to the right), 3 (nod), 4 (mouth movement) and 5 (blink). The"
                            + " CamelHwCloudFrsVideoActions exchange property replaces this option. faceLiveDetection fails"
                            + " if neither is set.",
              displayName = "Actions")
    @Metadata(required = false)
    private String actions;

    @UriParam(description = "The time of each action of the actions option in the video for faceLiveDetection: one"
                            + " start-end range per action, in the same order, in milliseconds from the start of the video"
                            + " and separated by commas, for example 1000-3000,4000-7000,9000-12000. The"
                            + " CamelHwCloudFrsVideoActionTimes exchange property replaces this option.",
              displayName = "Action Time")
    @Metadata(required = false)
    private String actionTimes;

    private FrsClient frsClient;

    public FaceRecognitionEndpoint() {
    }

    public FaceRecognitionEndpoint(String uri, String operation, FaceRecognitionComponent component) {
        super(uri, component);
        this.operation = operation;
    }

    @Override
    public Producer createProducer() throws Exception {
        return new FaceRecognitionProducer(this);
    }

    @Override
    public Consumer createConsumer(Processor processor) throws Exception {
        throw new UnsupportedOperationException("consumer endpoint is not supported");
    }

    public String getOperation() {
        return operation;
    }

    /**
     * The operation that the producer performs: faceDetection to detect the faces in an image, faceVerification to
     * compare the faces in two images and tell how similar they are, or faceLiveDetection to tell whether the person in
     * a video is live, by comparing the actions in the video with the actions option.
     */
    public void setOperation(String operation) {
        this.operation = operation;
    }

    public ServiceKeys getServiceKeys() {
        return serviceKeys;
    }

    /**
     * The access key and secret key as an org.apache.camel.component.huaweicloud.common.models.ServiceKeys. Its
     * accessKey and its secretKey are each used when the option of the same name is not set.
     */
    public void setServiceKeys(ServiceKeys serviceKeys) {
        this.serviceKeys = serviceKeys;
    }

    public String getAccessKey() {
        return accessKey;
    }

    /**
     * The access key ID (AK) of the Huawei Cloud account, which signs the requests to FRS. If not set, the accessKey of
     * the serviceKeys option is used.
     */
    public void setAccessKey(String accessKey) {
        this.accessKey = accessKey;
    }

    public String getSecretKey() {
        return secretKey;
    }

    /**
     * The secret access key (SK) of the Huawei Cloud account, which signs the requests to FRS. If not set, the
     * secretKey of the serviceKeys option is used.
     */
    public void setSecretKey(String secretKey) {
        this.secretKey = secretKey;
    }

    public String getProjectId() {
        return projectId;
    }

    /**
     * The ID of the Huawei Cloud project that the requests to FRS are made in.
     */
    public void setProjectId(String projectId) {
        this.projectId = projectId;
    }

    public String getProxyHost() {
        return proxyHost;
    }

    /**
     * The host name or IP address of the proxy server for the requests to FRS. If not set, no proxy is used.
     */
    public void setProxyHost(String proxyHost) {
        this.proxyHost = proxyHost;
    }

    public int getProxyPort() {
        return proxyPort;
    }

    /**
     * The port of the proxy server. It is used only when the proxyHost option is set.
     */
    public void setProxyPort(int proxyPort) {
        this.proxyPort = proxyPort;
    }

    public String getProxyUser() {
        return proxyUser;
    }

    /**
     * The user name for the authentication with the proxy server. It is used only when the proxyHost option is set.
     */
    public void setProxyUser(String proxyUser) {
        this.proxyUser = proxyUser;
    }

    public String getProxyPassword() {
        return proxyPassword;
    }

    /**
     * The password for the authentication with the proxy server. It is used only when the proxyHost and proxyUser
     * options are set.
     */
    public void setProxyPassword(String proxyPassword) {
        this.proxyPassword = proxyPassword;
    }

    public boolean isIgnoreSslVerification() {
        return ignoreSslVerification;
    }

    /**
     * Whether to skip the verification of the TLS certificate of FRS. This is unsafe, and meant for testing only.
     */
    public void setIgnoreSslVerification(boolean ignoreSslVerification) {
        this.ignoreSslVerification = ignoreSslVerification;
    }

    public String getRegion() {
        return region;
    }

    /**
     * The region ID of FRS, for example cn-north-4. If the endpoint option is not set, the producer looks up the
     * endpoint of this region in the Huawei Cloud SDK, which knows cn-north-1, cn-north-4, cn-south-1, cn-east-3,
     * ap-southeast-1 and ap-southeast-2, and fails for any other region.
     */
    public void setRegion(String region) {
        this.region = region;
    }

    public String getEndpoint() {
        return endpoint;
    }

    /**
     * The URL of FRS, for example https://face.cn-north-4.myhuaweicloud.com. If set, the region option is not used.
     */
    public void setEndpoint(String endpoint) {
        this.endpoint = endpoint;
    }

    public String getImageBase64() {
        return imageBase64;
    }

    /**
     * The image for faceDetection, or the first image for faceVerification, as a Base64 string: JPG, JPEG, BMP or PNG,
     * at most 8 MB after Base64 encoding. The CamelHwCloudFrsImageBase64 exchange property replaces this option. Set
     * one of imageBase64, imageUrl and imageFilePath; if several are set, imageBase64 is used first, then imageUrl,
     * then imageFilePath.
     */
    public void setImageBase64(String imageBase64) {
        this.imageBase64 = imageBase64;
    }

    public String getImageUrl() {
        return imageUrl;
    }

    /**
     * The URL of the image for faceDetection, or of the first image for faceVerification: an object in an Object
     * Storage Service (OBS) bucket of Huawei Cloud that FRS has permission to read. The CamelHwCloudFrsImageUrl
     * exchange property replaces this option. It is used only when no Base64 image is set.
     */
    public void setImageUrl(String imageUrl) {
        this.imageUrl = imageUrl;
    }

    public String getImageFilePath() {
        return imageFilePath;
    }

    /**
     * The path of the local image file for faceDetection, or of the first image for faceVerification, which the
     * producer uploads to FRS: at most 8 MB, and less than 1 MB is recommended. The CamelHwCloudFrsImageFilePath
     * exchange property replaces this option. It is used only when no Base64 image and no image URL are set.
     */
    public void setImageFilePath(String imageFilePath) {
        this.imageFilePath = imageFilePath;
    }

    public String getAnotherImageBase64() {
        return anotherImageBase64;
    }

    /**
     * The second image for faceVerification, as a Base64 string: JPG, JPEG, BMP or PNG, at most 8 MB after Base64
     * encoding. The CamelHwCloudFrsAnotherImageBase64 exchange property replaces this option. The producer sends Base64
     * images only when both this and the first image (imageBase64) are set.
     */
    public void setAnotherImageBase64(String anotherImageBase64) {
        this.anotherImageBase64 = anotherImageBase64;
    }

    public String getAnotherImageUrl() {
        return anotherImageUrl;
    }

    /**
     * The URL of the second image for faceVerification: an object in an Object Storage Service (OBS) bucket of Huawei
     * Cloud that FRS has permission to read. The CamelHwCloudFrsAnotherImageUrl exchange property replaces this option.
     * The producer sends image URLs only when both this and the first image (imageUrl) are set, and the two images are
     * not both set as Base64.
     */
    public void setAnotherImageUrl(String anotherImageUrl) {
        this.anotherImageUrl = anotherImageUrl;
    }

    public String getAnotherImageFilePath() {
        return anotherImageFilePath;
    }

    /**
     * The path of the local file of the second image for faceVerification, which the producer uploads to FRS: at most 8
     * MB, and less than 1 MB is recommended. The CamelHwCloudFrsAnotherImageFilePath exchange property replaces this
     * option. The producer uploads image files only when both this and the first image (imageFilePath) are set, and the
     * two images are not both set as Base64 or as URLs.
     */
    public void setAnotherImageFilePath(String anotherImageFilePath) {
        this.anotherImageFilePath = anotherImageFilePath;
    }

    public String getVideoBase64() {
        return videoBase64;
    }

    /**
     * The video for faceLiveDetection as a Base64 string: at most 8 MB after Base64 encoding (200 KB to 2 MB is
     * recommended), 1 to 15 seconds long, in MP4, AVI, FLV, WEBM, ASF or MOV format. The CamelHwCloudFrsVideoBase64
     * exchange property replaces this option. Set one of videoBase64, videoUrl and videoFilePath; if several are set,
     * videoBase64 is used first, then videoUrl, then videoFilePath.
     */
    public void setVideoBase64(String videoBase64) {
        this.videoBase64 = videoBase64;
    }

    public String getVideoUrl() {
        return videoUrl;
    }

    /**
     * The URL of the video for faceLiveDetection: an object in an Object Storage Service (OBS) bucket of Huawei Cloud
     * that FRS has permission to read. The video is 1 to 15 seconds long, in MP4, AVI, FLV, WEBM, ASF or MOV format.
     * The CamelHwCloudFrsVideoUrl exchange property replaces this option. It is used only when no Base64 video is set.
     */
    public void setVideoUrl(String videoUrl) {
        this.videoUrl = videoUrl;
    }

    public String getVideoFilePath() {
        return videoFilePath;
    }

    /**
     * The path of the local video file for faceLiveDetection, which the producer uploads to FRS: at most 8 MB (200 KB
     * to 2 MB is recommended), 1 to 15 seconds long, in MP4, AVI, FLV, WEBM, ASF or MOV format. The
     * CamelHwCloudFrsVideoFilePath exchange property replaces this option. It is used only when no Base64 video and no
     * video URL are set.
     */
    public void setVideoFilePath(String videoFilePath) {
        this.videoFilePath = videoFilePath;
    }

    public String getActions() {
        return actions;
    }

    /**
     * The action list for faceLiveDetection: the codes of the actions that the person performs in the video, in order
     * and separated by commas, for example 1,3,2. The codes are 1 (turn the face to the left), 2 (turn the face to the
     * right), 3 (nod), 4 (mouth movement) and 5 (blink). The CamelHwCloudFrsVideoActions exchange property replaces
     * this option. faceLiveDetection fails if neither is set.
     */
    public void setActions(String actions) {
        this.actions = actions;
    }

    public String getActionTimes() {
        return actionTimes;
    }

    /**
     * The time of each action of the actions option in the video for faceLiveDetection: one start-end range per action,
     * in the same order, in milliseconds from the start of the video and separated by commas, for example
     * 1000-3000,4000-7000,9000-12000. The CamelHwCloudFrsVideoActionTimes exchange property replaces this option.
     */
    public void setActionTimes(String actionTimes) {
        this.actionTimes = actionTimes;
    }

    public FrsClient getFrsClient() {
        return frsClient;
    }

    public void setFrsClient(FrsClient frsClient) {
        this.frsClient = frsClient;
    }

}
