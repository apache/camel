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
package org.apache.camel.component.aws2.rekognition;

import org.apache.camel.spi.Metadata;

public interface Rekognition2Constants {

    /**
     * The operation that the producer performs, which replaces the operation option. The value is the name of the
     * operation, such as detectLabels.
     */
    @Metadata(description = "The operation that the producer performs, which replaces the operation option. The value is"
                            + " the name of the operation, such as detectLabels.",
              javaType = "org.apache.camel.component.aws2.rekognition.Rekognition2Operations")
    String OPERATION = "CamelAwsRekognitionOperation";

    /**
     * The ID of the face collection that the operation works on: the collection to create, delete or describe, or the
     * collection of the faces and users of indexFaces, listFaces, deleteFaces, searchFaces, searchFacesByImage,
     * createUser, deleteUser, listUsers, associateFaces, disassociateFaces, searchUsers and searchUsersByImage.
     */
    @Metadata(description = "The ID of the face collection that the operation works on: the collection to create,"
                            + " delete or describe, or the collection of the faces and users of indexFaces, listFaces,"
                            + " deleteFaces, searchFaces, searchFacesByImage, createUser, deleteUser, listUsers,"
                            + " associateFaces, disassociateFaces, searchUsers and searchUsersByImage.",
              javaType = "String")
    String COLLECTION_ID = "CamelAwsRekognitionCollectionId";

    /**
     * The ID of the user in the collection: the user to create or delete, or the user that associateFaces and
     * disassociateFaces associate the faces with or disassociate them from. listFaces returns only the faces of this
     * user, and searchUsers searches for the users that match this user. searchUsers takes either this header or
     * CamelAwsRekognitionFaceId.
     */
    @Metadata(description = "The ID of the user in the collection: the user to create or delete, or the user that"
                            + " associateFaces and disassociateFaces associate the faces with or disassociate them from."
                            + " listFaces returns only the faces of this user, and searchUsers searches for the users"
                            + " that match this user. searchUsers takes either this header or CamelAwsRekognitionFaceId.",
              javaType = "String")
    String USER_ID = "CamelAwsRekognitionUserId";

    /**
     * The IDs of the faces in the collection, as a collection of String: the faces that associateFaces associates with
     * the user (up to 100), that disassociateFaces disassociates from it, or that deleteFaces deletes. listFaces
     * returns only these faces.
     */
    @Metadata(description = "The IDs of the faces in the collection, as a collection of String: the faces that"
                            + " associateFaces associates with the user (up to 100), that disassociateFaces disassociates"
                            + " from it, or that deleteFaces deletes. listFaces returns only these faces.",
              javaType = "Collection<String>")
    String FACE_IDS = "CamelAwsRekognitionFaceIds";

    /**
     * The minimum confidence of the match between a face and a user, in percent from 0 to 100. associateFaces does not
     * associate a face whose match with a user that has faces already is of lower confidence (default 75), and
     * searchUsers and searchUsersByImage do not return the users whose match is of lower confidence (default 80).
     */
    @Metadata(description = "The minimum confidence of the match between a face and a user, in percent from 0 to 100."
                            + " associateFaces does not associate a face whose match with a user that has faces already is"
                            + " of lower confidence (default 75), and searchUsers and searchUsersByImage do not return the"
                            + " users whose match is of lower confidence (default 80).",
              javaType = "Float")
    String USER_MATCH_THRESHOLD = "CamelAwsRekognitionUserMatchThreshold";

    /**
     * Idempotency token of the request: a retry of associateFaces, createUser, deleteUser, disassociateFaces or
     * startMediaAnalysisJob with the same token is not processed again
     */
    @Metadata(description = "Idempotency token of the request: a retry of associateFaces, createUser, deleteUser, "
                            + "disassociateFaces or startMediaAnalysisJob with the same token is not processed again",
              javaType = "String")
    String CLIENT_REQUEST_TOKEN = "CamelAwsRekognitionClientRequestToken";

    /**
     * The source image of compareFaces, as an Image of the AWS SDK with the bytes or the Amazon S3 object of a JPEG or
     * PNG image. Its largest face is compared with the faces of the target image.
     */
    @Metadata(description = "The source image of compareFaces, as an Image of the AWS SDK with the bytes or the Amazon S3"
                            + " object of a JPEG or PNG image. Its largest face is compared with the faces of the target"
                            + " image.",
              javaType = "software.amazon.awssdk.services.rekognition.model.Image")
    String SOURCE_IMAGE = "CamelAwsRekognitionSourceImage";

    /**
     * The target image of compareFaces, as an Image of the AWS SDK with the bytes or the Amazon S3 object of a JPEG or
     * PNG image. Its faces, up to the 100 largest, are compared with the face of the source image.
     */
    @Metadata(description = "The target image of compareFaces, as an Image of the AWS SDK with the bytes or the Amazon S3"
                            + " object of a JPEG or PNG image. Its faces, up to the 100 largest, are compared with the face"
                            + " of the source image.",
              javaType = "software.amazon.awssdk.services.rekognition.model.Image")
    String TARGET_IMAGE = "CamelAwsRekognitionTargetImage";

    /**
     * The minimum similarity, in percent, of the faces that compareFaces returns as matches. If not set, Amazon
     * Rekognition uses 80.
     */
    @Metadata(description = "The minimum similarity, in percent, of the faces that compareFaces returns as matches. If"
                            + " not set, Amazon Rekognition uses 80.",
              javaType = "Float")
    String SIMILARITY_THRESHOLD = "CamelAwsRekognitionSimilarityThreshold";

    /**
     * How strictly compareFaces, indexFaces, searchFacesByImage and searchUsersByImage filter out the detected faces of
     * low quality before they use them: NONE, AUTO (Amazon Rekognition chooses), LOW, MEDIUM or HIGH. The default is
     * AUTO for indexFaces and NONE for the others. A filter other than NONE needs a collection of face model version 3
     * or later.
     */
    @Metadata(description = "How strictly compareFaces, indexFaces, searchFacesByImage and searchUsersByImage filter out"
                            + " the detected faces of low quality before they use them: NONE, AUTO (Amazon Rekognition"
                            + " chooses), LOW, MEDIUM or HIGH. The default is AUTO for indexFaces and NONE for the others."
                            + " A filter other than NONE needs a collection of face model version 3 or later.",
              javaType = "String")
    String QUALITY_FILTER = "CamelAwsRekognitionQualityFilter";

    /**
     * The image that detectFaces, detectLabels, detectModerationLabels, detectProtectiveEquipment, detectText,
     * indexFaces, recognizeCelebrities, searchFacesByImage and searchUsersByImage analyze, as an Image of the AWS SDK
     * with the bytes or the Amazon S3 object of a JPEG or PNG image. A byte array in this header is not used, and
     * neither is the body.
     */
    @Metadata(description = "The image that detectFaces, detectLabels, detectModerationLabels, detectProtectiveEquipment,"
                            + " detectText, indexFaces, recognizeCelebrities, searchFacesByImage and searchUsersByImage"
                            + " analyze, as an Image of the AWS SDK with the bytes or the Amazon S3 object of a JPEG or PNG"
                            + " image. A byte array in this header is not used, and neither is the body.",
              javaType = "software.amazon.awssdk.services.rekognition.model.Image")
    String IMAGE = "CamelAwsRekognitionImage";

    /**
     * The facial attributes that detectFaces returns besides the default ones (bounding box, confidence, pose, quality
     * and landmarks): a collection or array of attribute names, such as FACE_OCCLUDED, EMOTIONS or ALL, or of Attribute
     * values of the AWS SDK, or a comma separated String of names.
     */
    @Metadata(description = "The facial attributes that detectFaces returns besides the default ones (bounding box,"
                            + " confidence, pose, quality and landmarks): a collection or array of attribute names, such as"
                            + " FACE_OCCLUDED, EMOTIONS or ALL, or of Attribute values of the AWS SDK, or a comma"
                            + " separated String of names.",
              javaType = "Collection<String>")
    String FACIAL_ATTRIBUTES = "CamelAwsRekognitionFacialAttributes";

    /**
     * The maximum number of labels that detectLabels returns, the ones of the highest confidence. If not set, Amazon
     * Rekognition returns up to 1000. It is used only with the GENERAL_LABELS feature.
     */
    @Metadata(description = "The maximum number of labels that detectLabels returns, the ones of the highest confidence."
                            + " If not set, Amazon Rekognition returns up to 1000. It is used only with the GENERAL_LABELS"
                            + " feature.",
              javaType = "Integer")
    String MAX_LABELS = "CamelAwsRekognitionMaxLabels";

    /**
     * The minimum confidence, in percent, of the labels that detectLabels and detectModerationLabels return. If not
     * set, detectLabels returns the labels of at least 55 and detectModerationLabels those of at least 50. detectLabels
     * uses it only with the GENERAL_LABELS feature.
     */
    @Metadata(description = "The minimum confidence, in percent, of the labels that detectLabels and"
                            + " detectModerationLabels return. If not set, detectLabels returns the labels of at least 55"
                            + " and detectModerationLabels those of at least 50. detectLabels uses it only with the"
                            + " GENERAL_LABELS feature.",
              javaType = "Float")
    String MIN_CONFIDENCE = "CamelAwsRekognitionMinConfidence";

    /**
     * The types of analysis that detectLabels performs: a collection or array of feature names, GENERAL_LABELS for the
     * labels of the objects, scenes and concepts, and IMAGE_PROPERTIES for the quality and the colors of the image, or
     * of DetectLabelsFeatureName values of the AWS SDK, or a comma separated String of names. If not set, Amazon
     * Rekognition uses GENERAL_LABELS.
     */
    @Metadata(description = "The types of analysis that detectLabels performs: a collection or array of feature names,"
                            + " GENERAL_LABELS for the labels of the objects, scenes and concepts, and IMAGE_PROPERTIES for"
                            + " the quality and the colors of the image, or of DetectLabelsFeatureName values of the AWS"
                            + " SDK, or a comma separated String of names. If not set, Amazon Rekognition uses"
                            + " GENERAL_LABELS.",
              javaType = "Collection<String>")
    String FEATURES = "CamelAwsRekognitionFeatures";

    /**
     * The filters of detectLabels, as a DetectLabelsSettings of the AWS SDK: the labels or label categories to include
     * or exclude for GENERAL_LABELS, and the maximum number of dominant colors for IMAGE_PROPERTIES.
     */
    @Metadata(description = "The filters of detectLabels, as a DetectLabelsSettings of the AWS SDK: the labels or label"
                            + " categories to include or exclude for GENERAL_LABELS, and the maximum number of dominant"
                            + " colors for IMAGE_PROPERTIES.",
              javaType = "software.amazon.awssdk.services.rekognition.model.DetectLabelsSettings")
    String DETECT_LABELS_SETTINGS = "CamelAwsRekognitionDetectLabelsSettings";

    /**
     * The human review of the image by detectModerationLabels, as a HumanLoopConfig of the AWS SDK with the name of the
     * human loop and the ARN of the flow definition, created with the CreateFlowDefinition operation of Amazon
     * SageMaker.
     */
    @Metadata(description = "The human review of the image by detectModerationLabels, as a HumanLoopConfig of the AWS SDK"
                            + " with the name of the human loop and the ARN of the flow definition, created with the"
                            + " CreateFlowDefinition operation of Amazon SageMaker.",
              javaType = "software.amazon.awssdk.services.rekognition.model.HumanLoopConfig")
    String HUMAN_LOOP_CONFIG = "CamelAwsRekognitionHumanLoopConfig";

    /**
     * The ARN of the project version of the custom adapter that detectModerationLabels uses, which the CreateProject
     * and CreateProjectVersion operations of Amazon Rekognition create.
     */
    @Metadata(description = "The ARN of the project version of the custom adapter that detectModerationLabels uses, which"
                            + " the CreateProject and CreateProjectVersion operations of Amazon Rekognition create.",
              javaType = "String")
    String PROJECT_VERSION = "CamelAwsRekognitionProjectVersion";

    /**
     * The summary that detectProtectiveEquipment returns, as a ProtectiveEquipmentSummarizationAttributes of the AWS
     * SDK: the minimum confidence and the types of protective equipment (FACE_COVER, HAND_COVER, HEAD_COVER) that a
     * person must wear. If not set, the response has no summary.
     */
    @Metadata(description = "The summary that detectProtectiveEquipment returns, as a"
                            + " ProtectiveEquipmentSummarizationAttributes of the AWS SDK: the minimum confidence and the"
                            + " types of protective equipment (FACE_COVER, HAND_COVER, HEAD_COVER) that a person must wear."
                            + " If not set, the response has no summary.",
              javaType = "software.amazon.awssdk.services.rekognition.model.ProtectiveEquipmentSummarizationAttributes")
    String PROTECTIVE_EQUIPMENT_SUMMARIZATION_ATTRIBUTES = "CamelAwsRekognitionProtectiveEquipmentSummarizationAttributes";

    /**
     * The filters of detectText, as a DetectTextFilters of the AWS SDK: the minimum confidence and bounding box size of
     * the words to return, and the regions of the image to look in.
     */
    @Metadata(description = "The filters of detectText, as a DetectTextFilters of the AWS SDK: the minimum confidence"
                            + " and bounding box size of the words to return, and the regions of the image to look in.",
              javaType = "software.amazon.awssdk.services.rekognition.model.DetectTextFilters")
    String WORD_FILTER = "CamelAwsRekognitionWordFilter";

    /**
     * The ID of the celebrity that getCelebrityInfo returns the name and links of, as returned by recognizeCelebrities.
     */
    @Metadata(description = "The ID of the celebrity that getCelebrityInfo returns the name and links of, as returned"
                            + " by recognizeCelebrities.",
              javaType = "String")
    String CELEBRITY_ID = "CamelAwsRekognitionCelebrityId";

    /**
     * The ID of the media analysis job that getMediaAnalysisJob returns, as returned by startMediaAnalysisJob.
     */
    @Metadata(description = "The ID of the media analysis job that getMediaAnalysisJob returns, as returned by"
                            + " startMediaAnalysisJob.",
              javaType = "String")
    String JOB_ID = "CamelAwsRekognitionJobId";

    /**
     * The name of the media analysis job that startMediaAnalysisJob starts. It does not have to be unique.
     */
    @Metadata(description = "The name of the media analysis job that startMediaAnalysisJob starts. It does not have to"
                            + " be unique.",
              javaType = "String")
    String JOB_NAME = "CamelAwsRekognitionJobName";

    /**
     * The input of startMediaAnalysisJob, as a MediaAnalysisInput of the AWS SDK with the Amazon S3 object of the
     * manifest file that lists the images to analyze.
     */
    @Metadata(description = "The input of startMediaAnalysisJob, as a MediaAnalysisInput of the AWS SDK with the Amazon S3"
                            + " object of the manifest file that lists the images to analyze.",
              javaType = "software.amazon.awssdk.services.rekognition.model.MediaAnalysisInput")
    String INPUT = "CamelAwsRekognitionInput";

    /**
     * Where startMediaAnalysisJob stores the results, as a MediaAnalysisOutputConfig of the AWS SDK with the Amazon S3
     * bucket and key prefix.
     */
    @Metadata(description = "Where startMediaAnalysisJob stores the results, as a MediaAnalysisOutputConfig of the AWS SDK"
                            + " with the Amazon S3 bucket and key prefix.",
              javaType = "software.amazon.awssdk.services.rekognition.model.MediaAnalysisOutputConfig")
    String OUTPUT_CONFIG = "CamelAwsRekognitionOutputConfig";

    /**
     * What startMediaAnalysisJob does, as a MediaAnalysisOperationsConfig of the AWS SDK, which holds the configuration
     * of the detectModerationLabels analysis.
     */
    @Metadata(description = "What startMediaAnalysisJob does, as a MediaAnalysisOperationsConfig of the AWS SDK, which"
                            + " holds the configuration of the detectModerationLabels analysis.",
              javaType = "software.amazon.awssdk.services.rekognition.model.MediaAnalysisOperationsConfig")
    String OPERATIONS_CONFIG = "CamelAwsRekognitionOperationsConfig";

    /**
     * The name or ARN of the customer managed AWS KMS key that encrypts the images that startMediaAnalysisJob copies
     * and the results it writes to Amazon S3.
     */
    @Metadata(description = "The name or ARN of the customer managed AWS KMS key that encrypts the images that"
                            + " startMediaAnalysisJob copies and the results it writes to Amazon S3.",
              javaType = "String")
    String KMS_KEY_ID = "CamelAwsRekognitionKmsKeyId";

    /**
     * An ID of your choice that indexFaces assigns to all the faces it detects in the image, for example the name of
     * the image file. listFaces returns it with each face.
     */
    @Metadata(description = "An ID of your choice that indexFaces assigns to all the faces it detects in the image, for"
                            + " example the name of the image file. listFaces returns it with each face.",
              javaType = "String")
    String EXTERNAL_IMAGE_ID = "CamelAwsRekognitionExternalImageId";

    /**
     * The facial attributes that indexFaces returns besides the default ones (bounding box, confidence, pose, quality
     * and landmarks): a collection or array of attribute names, such as FACE_OCCLUDED, EMOTIONS or ALL, or of Attribute
     * values of the AWS SDK, or a comma separated String of names.
     */
    @Metadata(description = "The facial attributes that indexFaces returns besides the default ones (bounding box,"
                            + " confidence, pose, quality and landmarks): a collection or array of attribute names, such as"
                            + " FACE_OCCLUDED, EMOTIONS or ALL, or of Attribute values of the AWS SDK, or a comma"
                            + " separated String of names.",
              javaType = "Collection<String>")
    String DETECTION_ATTRIBUTES = "CamelAwsRekognitionDetectionAttributes";

    /**
     * The maximum number of faces: the faces that indexFaces indexes (at least 1, and it indexes at most 100 even if
     * this is larger; the faces of the lowest quality and then the smallest are left out first), or the matching faces
     * of the highest confidence that searchFaces and searchFacesByImage return.
     */
    @Metadata(description = "The maximum number of faces: the faces that indexFaces indexes (at least 1, and it indexes"
                            + " at most 100 even if this is larger; the faces of the lowest quality and then the smallest"
                            + " are left out first), or the matching faces of the highest confidence that searchFaces and"
                            + " searchFacesByImage return.",
              javaType = "Integer")
    String MAX_FACES = "CamelAwsRekognitionMaxFaces";

    /**
     * The maximum number of results that listCollections, listFaces, listUsers and listMediaAnalysisJobs return in one
     * response. Use CamelAwsRekognitionNextToken to get the next results.
     */
    @Metadata(description = "The maximum number of results that listCollections, listFaces, listUsers and"
                            + " listMediaAnalysisJobs return in one response. Use CamelAwsRekognitionNextToken to get the"
                            + " next results.",
              javaType = "Integer")
    String MAX_RESULTS = "CamelAwsRekognitionMaxResults";

    /**
     * The NextToken of the previous response of listCollections, listFaces, listUsers or listMediaAnalysisJobs, to get
     * the next results.
     */
    @Metadata(description = "The NextToken of the previous response of listCollections, listFaces, listUsers or"
                            + " listMediaAnalysisJobs, to get the next results.",
              javaType = "String")
    String NEXT_TOKEN = "CamelAwsRekognitionNextToken";

    /**
     * The ID of a face in the collection, as returned by indexFaces: searchFaces searches for the faces that match it,
     * and searchUsers for the users that match it. searchUsers takes either this header or CamelAwsRekognitionUserId.
     */
    @Metadata(description = "The ID of a face in the collection, as returned by indexFaces: searchFaces searches for the"
                            + " faces that match it, and searchUsers for the users that match it. searchUsers takes either"
                            + " this header or CamelAwsRekognitionUserId.",
              javaType = "String")
    String FACE_ID = "CamelAwsRekognitionFaceId";

    /**
     * The minimum confidence, in percent, of the matching faces that searchFaces and searchFacesByImage return. If not
     * set, Amazon Rekognition uses 80.
     */
    @Metadata(description = "The minimum confidence, in percent, of the matching faces that searchFaces and"
                            + " searchFacesByImage return. If not set, Amazon Rekognition uses 80.",
              javaType = "Float")
    String FACE_MATCH_THRESHOLD = "CamelAwsRekognitionFaceMatchThreshold";

    /**
     * The maximum number of matching users that searchUsers and searchUsersByImage return.
     */
    @Metadata(description = "The maximum number of matching users that searchUsers and searchUsersByImage return.",
              javaType = "Integer")
    String MAX_USERS = "CamelAwsRekognitionMaxUsers";

}
