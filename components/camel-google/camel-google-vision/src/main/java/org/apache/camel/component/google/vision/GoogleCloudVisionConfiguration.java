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
package org.apache.camel.component.google.vision;

import com.google.cloud.vision.v1.ImageAnnotatorClient;
import org.apache.camel.RuntimeCamelException;
import org.apache.camel.component.google.common.GoogleCommonConfiguration;
import org.apache.camel.spi.Metadata;
import org.apache.camel.spi.UriParam;
import org.apache.camel.spi.UriParams;
import org.apache.camel.spi.UriPath;

@UriParams
public class GoogleCloudVisionConfiguration implements Cloneable, GoogleCommonConfiguration {

    @UriPath(label = "common",
             description = "The detection to run on the image, which selects the Feature.Type of the request: labelDetection,"
                           + " textDetection, documentTextDetection, faceDetection, landmarkDetection, logoDetection,"
                           + " safeSearchDetection, imagePropertiesDetection, webDetection, objectLocalization or"
                           + " cropHintsDetection. The name is case-sensitive, and an unknown name fails the start of the route."
                           + " The CamelGoogleCloudVisionOperation header overrides it, and with pojoRequest=true it is"
                           + " ignored (and not checked).",
             enums = "labelDetection,textDetection,faceDetection,landmarkDetection,logoDetection,safeSearchDetection,"
                     + "imagePropertiesDetection,webDetection,objectLocalization,cropHintsDetection,documentTextDetection")
    @Metadata(required = true)
    private String operation;

    @UriParam(label = "common",
              description = "The service account key file (JSON) used to create the ImageAnnotatorClient. It is loaded as a"
                            + " resource with the classpath:, file:, http: or https: prefix. A value without a prefix is"
                            + " looked up on the classpath first, then in the file system. When not set, the Application Default Credentials are used, for example"
                            + " from the GOOGLE_APPLICATION_CREDENTIALS environment variable. Not used when the client option is"
                            + " set.")
    private String serviceAccountKey;

    @UriParam(label = "producer",
              description = "The maximum number of results of the Feature, such as the number of labels of labelDetection."
                            + " When not set (or 0), the service uses its own default. It does not apply to textDetection,"
                            + " documentTextDetection and cropHintsDetection, and is not used with pojoRequest=true.")
    private Integer maxResults;

    @UriParam(defaultValue = "false",
              description = "Whether the message body is an AnnotateImageRequest of the Google Cloud SDK, which is sent as it"
                            + " is. The request then carries the image and its features, so the operation and maxResults"
                            + " options and the operation header are not used, and the body of the reply is the whole"
                            + " AnnotateImageResponse.")
    private boolean pojoRequest;

    @UriParam(label = "advanced",
              description = "The ImageAnnotatorClient to use for the calls. When not set, a single ImageAnnotatorClient in the"
                            + " registry is used, otherwise the endpoint creates one with the serviceAccountKey or the"
                            + " Application Default Credentials and closes it when it stops. A client that is set or autowired"
                            + " is not closed by the endpoint.")
    @Metadata(autowired = true)
    private ImageAnnotatorClient client;

    public String getOperation() {
        return operation;
    }

    /**
     * The detection to run on the image, which selects the Feature.Type of the request: labelDetection, textDetection,
     * documentTextDetection, faceDetection, landmarkDetection, logoDetection, safeSearchDetection,
     * imagePropertiesDetection, webDetection, objectLocalization or cropHintsDetection. The name is case-sensitive, and
     * an unknown name fails the start of the route. The CamelGoogleCloudVisionOperation header overrides it, and with
     * pojoRequest=true it is ignored (and not checked).
     */
    public void setOperation(String operation) {
        this.operation = operation;
    }

    @Override
    public String getServiceAccountKey() {
        return serviceAccountKey;
    }

    /**
     * The service account key file (JSON) used to create the ImageAnnotatorClient. It is loaded as a resource with the
     * classpath:, file:, http: or https: prefix. A value without a prefix is looked up on the classpath first, then in
     * the file system. When not set, the Application Default Credentials are used, for example from the
     * GOOGLE_APPLICATION_CREDENTIALS environment variable. Not used when the client option is set.
     */
    public void setServiceAccountKey(String serviceAccountKey) {
        this.serviceAccountKey = serviceAccountKey;
    }

    public Integer getMaxResults() {
        return maxResults;
    }

    /**
     * The maximum number of results of the Feature, such as the number of labels of labelDetection. When not set (or
     * 0), the service uses its own default. It does not apply to textDetection, documentTextDetection and
     * cropHintsDetection, and is not used with pojoRequest=true.
     */
    public void setMaxResults(Integer maxResults) {
        this.maxResults = maxResults;
    }

    public ImageAnnotatorClient getClient() {
        return client;
    }

    /**
     * The ImageAnnotatorClient to use for the calls. When not set, a single ImageAnnotatorClient in the registry is
     * used, otherwise the endpoint creates one with the serviceAccountKey or the Application Default Credentials and
     * closes it when it stops. A client that is set or autowired is not closed by the endpoint.
     */
    public void setClient(ImageAnnotatorClient client) {
        this.client = client;
    }

    public boolean isPojoRequest() {
        return pojoRequest;
    }

    /**
     * Whether the message body is an AnnotateImageRequest of the Google Cloud SDK, which is sent as it is. The request
     * then carries the image and its features, so the operation and maxResults options and the operation header are not
     * used, and the body of the reply is the whole AnnotateImageResponse.
     */
    public void setPojoRequest(boolean pojoRequest) {
        this.pojoRequest = pojoRequest;
    }

    public GoogleCloudVisionConfiguration copy() {
        try {
            return (GoogleCloudVisionConfiguration) super.clone();
        } catch (CloneNotSupportedException e) {
            throw new RuntimeCamelException(e);
        }
    }
}
