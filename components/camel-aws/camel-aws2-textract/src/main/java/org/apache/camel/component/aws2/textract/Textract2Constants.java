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
package org.apache.camel.component.aws2.textract;

import org.apache.camel.spi.Metadata;

/**
 * Constants used in Camel AWS2 Textract module
 */
public interface Textract2Constants {
    /**
     * The operation to perform. It replaces the operation option.
     */
    @Metadata(label = "producer", description = "The operation to perform. It replaces the operation option.",
              javaType = "org.apache.camel.component.aws2.textract.Textract2Operations")
    String OPERATION = "CamelAwsTextractOperation";
    /**
     * The name of the S3 bucket of the document, used only when the s3Bucket option is not set. When the bucket and the
     * object are both known, the operation reads the document from that S3 object instead of the message body. Not used
     * with pojoRequest.
     */
    @Metadata(label = "producer",
              description = "The name of the S3 bucket of the document, used only when the s3Bucket option is not set."
                            + " When the bucket and the object are both known, the operation reads the document from that"
                            + " S3 object instead of the message body. Not used with pojoRequest.",
              javaType = "String")
    String S3_BUCKET = "CamelAwsTextractS3Bucket";
    /**
     * The name (key) of the S3 object of the document, used only when the s3Object option is not set. Not used with
     * pojoRequest.
     */
    @Metadata(label = "producer",
              description = "The name (key) of the S3 object of the document, used only when the s3Object option is not"
                            + " set. Not used with pojoRequest.",
              javaType = "String")
    String S3_OBJECT = "CamelAwsTextractS3Object";
    /**
     * The version of the S3 object of the document, used only when the s3ObjectVersion option is not set and the
     * document is an S3 object. Not used with pojoRequest.
     */
    @Metadata(label = "producer",
              description = "The version of the S3 object of the document, used only when the s3ObjectVersion option is"
                            + " not set and the document is an S3 object. Not used with pojoRequest.",
              javaType = "String")
    String S3_OBJECT_VERSION = "CamelAwsTextractS3ObjectVersion";
    /**
     * The ID of the job of an asynchronous operation. The startDocumentTextDetection, startDocumentAnalysis and
     * startExpenseAnalysis operations set it to the job ID of the response. The getDocumentTextDetection,
     * getDocumentAnalysis and getExpenseAnalysis operations read the job ID from it, or else from the body as text (not
     * with pojoRequest).
     */
    @Metadata(label = "producer",
              description = "The ID of the job of an asynchronous operation. The startDocumentTextDetection,"
                            + " startDocumentAnalysis and startExpenseAnalysis operations set it to the job ID of the"
                            + " response. The getDocumentTextDetection, getDocumentAnalysis and getExpenseAnalysis"
                            + " operations read the job ID from it, or else from the body as text (not with pojoRequest).",
              javaType = "String")
    String JOB_ID = "CamelAwsTextractJobId";
    /**
     * The maximum number of results in one page of the getDocumentTextDetection, getDocumentAnalysis and
     * getExpenseAnalysis operations. Amazon Textract returns at most 1000 (20 for getExpenseAnalysis), which is also
     * its default. Not used with pojoRequest.
     */
    @Metadata(label = "producer",
              description = "The maximum number of results in one page of the getDocumentTextDetection,"
                            + " getDocumentAnalysis and getExpenseAnalysis operations. Amazon Textract returns at most"
                            + " 1000 (20 for getExpenseAnalysis), which is also its default. Not used with pojoRequest.",
              javaType = "Integer")
    String MAX_RESULTS = "CamelAwsTextractMaxResults";
    /**
     * The pagination token to get the next page of results of the getDocumentTextDetection, getDocumentAnalysis and
     * getExpenseAnalysis operations: the nextToken of the previous response, which the producer does not copy into this
     * header itself. Not used with pojoRequest.
     */
    @Metadata(label = "producer",
              description = "The pagination token to get the next page of results of the getDocumentTextDetection,"
                            + " getDocumentAnalysis and getExpenseAnalysis operations: the nextToken of the previous"
                            + " response, which the producer does not copy into this header itself. Not used with"
                            + " pojoRequest.",
              javaType = "String")
    String NEXT_TOKEN = "CamelAwsTextractNextToken";
    /**
     * The feature types of the analyzeDocument and startDocumentAnalysis operations (TABLES, FORMS, QUERIES,
     * SIGNATURES, LAYOUT): a list or array of FeatureType or String values, or a String with comma separated values.
     * The String values are case-insensitive, and an unknown value fails. Without this header TABLES and FORMS are
     * used. QUERIES also needs a QueriesConfig with the queries, which the producer does not set: send an
     * AnalyzeDocumentRequest or a StartDocumentAnalysisRequest with pojoRequest for that. Not used with pojoRequest.
     */
    @Metadata(label = "producer",
              description = "The feature types of the analyzeDocument and startDocumentAnalysis operations (TABLES, FORMS,"
                            + " QUERIES, SIGNATURES, LAYOUT): a list or array of FeatureType or String values, or a String"
                            + " with comma separated values. The String values are case-insensitive, and an unknown value"
                            + " fails. Without this header TABLES and FORMS are used. QUERIES also needs a QueriesConfig with"
                            + " the queries, which the producer does not set: send an AnalyzeDocumentRequest or a"
                            + " StartDocumentAnalysisRequest with pojoRequest for that. Not used with pojoRequest.",
              javaType = "List<software.amazon.awssdk.services.textract.model.FeatureType>")
    String FEATURE_TYPES = "CamelAwsTextractFeatureTypes";
}
