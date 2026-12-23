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
package org.apache.camel.component.aws2.transcribe;

import java.util.List;
import java.util.Map;

import org.apache.camel.BindToRegistry;
import org.apache.camel.Exchange;
import org.apache.camel.builder.RouteBuilder;
import org.apache.camel.test.junit6.CamelTestSupport;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;
import software.amazon.awssdk.services.transcribe.TranscribeClient;
import software.amazon.awssdk.services.transcribe.model.CreateLanguageModelRequest;
import software.amazon.awssdk.services.transcribe.model.CreateLanguageModelResponse;
import software.amazon.awssdk.services.transcribe.model.CreateVocabularyFilterRequest;
import software.amazon.awssdk.services.transcribe.model.CreateVocabularyFilterResponse;
import software.amazon.awssdk.services.transcribe.model.CreateVocabularyRequest;
import software.amazon.awssdk.services.transcribe.model.CreateVocabularyResponse;
import software.amazon.awssdk.services.transcribe.model.DeleteTranscriptionJobRequest;
import software.amazon.awssdk.services.transcribe.model.DeleteTranscriptionJobResponse;
import software.amazon.awssdk.services.transcribe.model.DeleteVocabularyRequest;
import software.amazon.awssdk.services.transcribe.model.DeleteVocabularyResponse;
import software.amazon.awssdk.services.transcribe.model.ListTagsForResourceRequest;
import software.amazon.awssdk.services.transcribe.model.ListTagsForResourceResponse;
import software.amazon.awssdk.services.transcribe.model.ListTranscriptionJobsRequest;
import software.amazon.awssdk.services.transcribe.model.ListTranscriptionJobsResponse;
import software.amazon.awssdk.services.transcribe.model.ListVocabulariesRequest;
import software.amazon.awssdk.services.transcribe.model.ListVocabulariesResponse;
import software.amazon.awssdk.services.transcribe.model.ListVocabularyFiltersRequest;
import software.amazon.awssdk.services.transcribe.model.ListVocabularyFiltersResponse;
import software.amazon.awssdk.services.transcribe.model.StartMedicalTranscriptionJobRequest;
import software.amazon.awssdk.services.transcribe.model.StartMedicalTranscriptionJobResponse;
import software.amazon.awssdk.services.transcribe.model.TagResourceRequest;
import software.amazon.awssdk.services.transcribe.model.TagResourceResponse;
import software.amazon.awssdk.services.transcribe.model.UntagResourceRequest;
import software.amazon.awssdk.services.transcribe.model.UntagResourceResponse;
import software.amazon.awssdk.services.transcribe.model.UpdateVocabularyRequest;
import software.amazon.awssdk.services.transcribe.model.UpdateVocabularyResponse;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;

/**
 * These operations were previously declared but implemented as empty methods, so selecting them was a silent no-op.
 * Each test proves the operation now reaches the AWS client with the headers it was given.
 */
public class Transcribe2ProducerImplementedOperationsTest extends CamelTestSupport {

    @BindToRegistry("transcribeClient")
    private final TranscribeClient transcribeClient = mock(TranscribeClient.class);

    @Test
    public void createVocabularyFilterUsesNameLanguageAndWords() throws Exception {
        when(transcribeClient.createVocabularyFilter(any(CreateVocabularyFilterRequest.class)))
                .thenReturn(CreateVocabularyFilterResponse.builder().build());

        template.send("direct:createVocabularyFilter", exchange -> {
            exchange.getIn().setHeader(Transcribe2Constants.VOCABULARY_FILTER_NAME, "my-filter");
            exchange.getIn().setHeader(Transcribe2Constants.LANGUAGE_CODE, "en-US");
            exchange.getIn().setHeader(Transcribe2Constants.VOCABULARY_PHRASES, List.of("foo", "bar"));
        });

        ArgumentCaptor<CreateVocabularyFilterRequest> captor
                = ArgumentCaptor.forClass(CreateVocabularyFilterRequest.class);
        verify(transcribeClient).createVocabularyFilter(captor.capture());
        assertThat(captor.getValue().vocabularyFilterName()).isEqualTo("my-filter");
        assertThat(captor.getValue().languageCodeAsString()).isEqualTo("en-US");
        assertThat(captor.getValue().words()).containsExactly("foo", "bar");
    }

    @Test
    public void createVocabularySendsEachPhraseAndTheFileUri() throws Exception {
        when(transcribeClient.createVocabulary(any(CreateVocabularyRequest.class)))
                .thenReturn(CreateVocabularyResponse.builder().build());

        template.send("direct:createVocabulary", exchange -> {
            exchange.getIn().setHeader(Transcribe2Constants.VOCABULARY_NAME, "my-vocabulary");
            exchange.getIn().setHeader(Transcribe2Constants.LANGUAGE_CODE, "en-US");
            exchange.getIn().setHeader(Transcribe2Constants.VOCABULARY_PHRASES, List.of("camel", "kamelet"));
            exchange.getIn().setHeader(Transcribe2Constants.VOCABULARY_FILE_URI, "s3://bucket/vocabulary.txt");
        });

        ArgumentCaptor<CreateVocabularyRequest> captor = ArgumentCaptor.forClass(CreateVocabularyRequest.class);
        verify(transcribeClient).createVocabulary(captor.capture());
        assertThat(captor.getValue().vocabularyName()).isEqualTo("my-vocabulary");
        assertThat(captor.getValue().phrases()).containsExactly("camel", "kamelet");
        assertThat(captor.getValue().vocabularyFileUri()).isEqualTo("s3://bucket/vocabulary.txt");
    }

    @Test
    public void createVocabularyTakesASinglePhraseAsAList() throws Exception {
        when(transcribeClient.createVocabulary(any(CreateVocabularyRequest.class)))
                .thenReturn(CreateVocabularyResponse.builder().build());

        template.send("direct:createVocabulary", exchange -> {
            exchange.getIn().setHeader(Transcribe2Constants.VOCABULARY_NAME, "my-vocabulary");
            exchange.getIn().setHeader(Transcribe2Constants.VOCABULARY_PHRASES, "camel");
        });

        ArgumentCaptor<CreateVocabularyRequest> captor = ArgumentCaptor.forClass(CreateVocabularyRequest.class);
        verify(transcribeClient).createVocabulary(captor.capture());
        assertThat(captor.getValue().phrases()).containsExactly("camel");
    }

    @Test
    public void createVocabularyFailsWithPhrasesOfAnotherType() {
        Exchange exchange = template.send("direct:createVocabulary", e -> {
            e.getIn().setHeader(Transcribe2Constants.VOCABULARY_NAME, "my-vocabulary");
            e.getIn().setHeader(Transcribe2Constants.VOCABULARY_PHRASES, 42);
        });

        assertThat(exchange.getException()).isInstanceOf(IllegalArgumentException.class)
                .hasMessageContaining(Transcribe2Constants.VOCABULARY_PHRASES);
        verifyNoInteractions(transcribeClient);
    }

    @Test
    public void updateVocabularySendsEachPhraseAndTheFileUri() throws Exception {
        when(transcribeClient.updateVocabulary(any(UpdateVocabularyRequest.class)))
                .thenReturn(UpdateVocabularyResponse.builder().build());

        template.send("direct:updateVocabulary", exchange -> {
            exchange.getIn().setHeader(Transcribe2Constants.VOCABULARY_NAME, "my-vocabulary");
            exchange.getIn().setHeader(Transcribe2Constants.VOCABULARY_PHRASES, List.of("camel", "kamelet"));
            exchange.getIn().setHeader(Transcribe2Constants.VOCABULARY_FILE_URI, "s3://bucket/vocabulary.txt");
        });

        ArgumentCaptor<UpdateVocabularyRequest> captor = ArgumentCaptor.forClass(UpdateVocabularyRequest.class);
        verify(transcribeClient).updateVocabulary(captor.capture());
        assertThat(captor.getValue().phrases()).containsExactly("camel", "kamelet");
        assertThat(captor.getValue().vocabularyFileUri()).isEqualTo("s3://bucket/vocabulary.txt");
    }

    @Test
    public void deleteVocabularySetsTheResponseAsBody() throws Exception {
        DeleteVocabularyResponse response = DeleteVocabularyResponse.builder().build();
        when(transcribeClient.deleteVocabulary(any(DeleteVocabularyRequest.class))).thenReturn(response);

        Exchange exchange = template.send("direct:deleteVocabulary", e -> {
            e.getIn().setHeader(Transcribe2Constants.VOCABULARY_NAME, "my-vocabulary");
            e.getIn().setBody("the body of the step before");
        });

        assertThat(exchange.getMessage().getBody()).isSameAs(response);
    }

    @Test
    public void deleteTranscriptionJobSetsTheResponseAsBody() throws Exception {
        DeleteTranscriptionJobResponse response = DeleteTranscriptionJobResponse.builder().build();
        when(transcribeClient.deleteTranscriptionJob(any(DeleteTranscriptionJobRequest.class))).thenReturn(response);

        Exchange exchange = template.send("direct:deleteTranscriptionJob", e -> {
            e.getIn().setHeader(Transcribe2Constants.TRANSCRIPTION_JOB_NAME, "my-job");
            e.getIn().setBody("the body of the step before");
        });

        assertThat(exchange.getMessage().getBody()).isSameAs(response);
    }

    @Test
    public void noOperationFails() {
        Exchange exchange = template.send("direct:noOperation", e -> e.getIn().setBody("test"));

        assertThat(exchange.getException()).isInstanceOf(IllegalArgumentException.class)
                .hasMessage("Operation must be specified with the operation option");
        verifyNoInteractions(transcribeClient);
    }

    @Test
    public void listVocabularyFiltersUsesNameContainsAndMaxResults() throws Exception {
        when(transcribeClient.listVocabularyFilters(any(ListVocabularyFiltersRequest.class)))
                .thenReturn(ListVocabularyFiltersResponse.builder().build());

        template.send("direct:listVocabularyFilters", exchange -> {
            exchange.getIn().setHeader(Transcribe2Constants.JOB_NAME_CONTAINS, "prod");
            exchange.getIn().setHeader(Transcribe2Constants.MAX_RESULTS, 25);
        });

        ArgumentCaptor<ListVocabularyFiltersRequest> captor = ArgumentCaptor.forClass(ListVocabularyFiltersRequest.class);
        verify(transcribeClient).listVocabularyFilters(captor.capture());
        assertThat(captor.getValue().nameContains()).isEqualTo("prod");
        assertThat(captor.getValue().maxResults()).isEqualTo(25);
    }

    @Test
    public void createLanguageModelBuildsInputDataConfig() throws Exception {
        when(transcribeClient.createLanguageModel(any(CreateLanguageModelRequest.class)))
                .thenReturn(CreateLanguageModelResponse.builder().build());

        template.send("direct:createLanguageModel", exchange -> {
            exchange.getIn().setHeader(Transcribe2Constants.LANGUAGE_MODEL_NAME, "my-model");
            exchange.getIn().setHeader(Transcribe2Constants.BASE_MODEL_NAME, "WideBand");
            exchange.getIn().setHeader(Transcribe2Constants.INPUT_DATA_S3_URI, "s3://bucket/training");
            exchange.getIn().setHeader(Transcribe2Constants.DATA_ACCESS_ROLE_ARN, "arn:aws:iam::1:role/r");
        });

        ArgumentCaptor<CreateLanguageModelRequest> captor = ArgumentCaptor.forClass(CreateLanguageModelRequest.class);
        verify(transcribeClient).createLanguageModel(captor.capture());
        assertThat(captor.getValue().modelName()).isEqualTo("my-model");
        assertThat(captor.getValue().baseModelNameAsString()).isEqualTo("WideBand");
        assertThat(captor.getValue().inputDataConfig().s3Uri()).isEqualTo("s3://bucket/training");
        assertThat(captor.getValue().inputDataConfig().dataAccessRoleArn()).isEqualTo("arn:aws:iam::1:role/r");
    }

    @Test
    public void startMedicalTranscriptionJobBuildsMediaAndSpecialty() throws Exception {
        when(transcribeClient.startMedicalTranscriptionJob(any(StartMedicalTranscriptionJobRequest.class)))
                .thenReturn(StartMedicalTranscriptionJobResponse.builder().build());

        template.send("direct:startMedicalTranscriptionJob", exchange -> {
            exchange.getIn().setHeader(Transcribe2Constants.MEDICAL_TRANSCRIPTION_JOB_NAME, "job-1");
            exchange.getIn().setHeader(Transcribe2Constants.LANGUAGE_CODE, "en-US");
            exchange.getIn().setHeader(Transcribe2Constants.MEDIA_URI, "s3://bucket/audio.wav");
            exchange.getIn().setHeader(Transcribe2Constants.OUTPUT_BUCKET_NAME, "out-bucket");
            exchange.getIn().setHeader(Transcribe2Constants.SPECIALTY, "PRIMARYCARE");
            exchange.getIn().setHeader(Transcribe2Constants.TYPE, "DICTATION");
        });

        ArgumentCaptor<StartMedicalTranscriptionJobRequest> captor
                = ArgumentCaptor.forClass(StartMedicalTranscriptionJobRequest.class);
        verify(transcribeClient).startMedicalTranscriptionJob(captor.capture());
        assertThat(captor.getValue().medicalTranscriptionJobName()).isEqualTo("job-1");
        assertThat(captor.getValue().media().mediaFileUri()).isEqualTo("s3://bucket/audio.wav");
        assertThat(captor.getValue().outputBucketName()).isEqualTo("out-bucket");
        assertThat(captor.getValue().specialtyAsString()).isEqualTo("PRIMARYCARE");
        assertThat(captor.getValue().typeAsString()).isEqualTo("DICTATION");
    }

    @Test
    public void tagResourceConvertsTheTagMap() throws Exception {
        when(transcribeClient.tagResource(any(TagResourceRequest.class)))
                .thenReturn(TagResourceResponse.builder().build());

        template.send("direct:tagResource", exchange -> {
            exchange.getIn().setHeader(Transcribe2Constants.RESOURCE_ARN, "arn:aws:transcribe:::job/j");
            exchange.getIn().setHeader(Transcribe2Constants.TAGS, Map.of("env", "prod"));
        });

        ArgumentCaptor<TagResourceRequest> captor = ArgumentCaptor.forClass(TagResourceRequest.class);
        verify(transcribeClient).tagResource(captor.capture());
        assertThat(captor.getValue().resourceArn()).isEqualTo("arn:aws:transcribe:::job/j");
        assertThat(captor.getValue().tags()).hasSize(1);
        assertThat(captor.getValue().tags().get(0).key()).isEqualTo("env");
        assertThat(captor.getValue().tags().get(0).value()).isEqualTo("prod");
    }

    @Test
    public void untagResourceUsesTagKeys() throws Exception {
        when(transcribeClient.untagResource(any(UntagResourceRequest.class)))
                .thenReturn(UntagResourceResponse.builder().build());

        template.send("direct:untagResource", exchange -> {
            exchange.getIn().setHeader(Transcribe2Constants.RESOURCE_ARN, "arn:aws:transcribe:::job/j");
            exchange.getIn().setHeader(Transcribe2Constants.TAG_KEYS, List.of("env", "team"));
        });

        ArgumentCaptor<UntagResourceRequest> captor = ArgumentCaptor.forClass(UntagResourceRequest.class);
        verify(transcribeClient).untagResource(captor.capture());
        assertThat(captor.getValue().tagKeys()).containsExactly("env", "team");
    }

    @Test
    public void listTagsForResourceUsesResourceArn() throws Exception {
        when(transcribeClient.listTagsForResource(any(ListTagsForResourceRequest.class)))
                .thenReturn(ListTagsForResourceResponse.builder().build());

        template.send("direct:listTagsForResource",
                exchange -> exchange.getIn().setHeader(Transcribe2Constants.RESOURCE_ARN, "arn:aws:transcribe:::job/j"));

        ArgumentCaptor<ListTagsForResourceRequest> captor = ArgumentCaptor.forClass(ListTagsForResourceRequest.class);
        verify(transcribeClient).listTagsForResource(captor.capture());
        assertThat(captor.getValue().resourceArn()).isEqualTo("arn:aws:transcribe:::job/j");
    }

    @Test
    public void listTranscriptionJobsReadsThePagingHeaders() throws Exception {
        when(transcribeClient.listTranscriptionJobs(any(ListTranscriptionJobsRequest.class)))
                .thenReturn(ListTranscriptionJobsResponse.builder().build());

        template.send("direct:listTranscriptionJobs", exchange -> {
            exchange.getIn().setHeader(Transcribe2Constants.JOB_NAME_CONTAINS, "job");
            exchange.getIn().setHeader(Transcribe2Constants.STATUS, "COMPLETED");
            exchange.getIn().setHeader(Transcribe2Constants.MAX_RESULTS, 20);
            exchange.getIn().setHeader(Transcribe2Constants.NEXT_TOKEN, "token-2");
        });

        ArgumentCaptor<ListTranscriptionJobsRequest> captor = ArgumentCaptor.forClass(ListTranscriptionJobsRequest.class);
        verify(transcribeClient).listTranscriptionJobs(captor.capture());
        assertThat(captor.getValue().jobNameContains()).isEqualTo("job");
        assertThat(captor.getValue().statusAsString()).isEqualTo("COMPLETED");
        assertThat(captor.getValue().maxResults()).isEqualTo(20);
        assertThat(captor.getValue().nextToken()).isEqualTo("token-2");
    }

    @Test
    public void listVocabulariesReadsThePagingAndNameHeaders() throws Exception {
        when(transcribeClient.listVocabularies(any(ListVocabulariesRequest.class)))
                .thenReturn(ListVocabulariesResponse.builder().build());

        template.send("direct:listVocabularies", exchange -> {
            exchange.getIn().setHeader(Transcribe2Constants.JOB_NAME_CONTAINS, "vocab");
            exchange.getIn().setHeader(Transcribe2Constants.STATUS, "READY");
            exchange.getIn().setHeader(Transcribe2Constants.MAX_RESULTS, "10");
            exchange.getIn().setHeader(Transcribe2Constants.NEXT_TOKEN, "token-3");
        });

        ArgumentCaptor<ListVocabulariesRequest> captor = ArgumentCaptor.forClass(ListVocabulariesRequest.class);
        verify(transcribeClient).listVocabularies(captor.capture());
        assertThat(captor.getValue().nameContains()).isEqualTo("vocab");
        assertThat(captor.getValue().stateEqualsAsString()).isEqualTo("READY");
        assertThat(captor.getValue().maxResults()).isEqualTo(10);
        assertThat(captor.getValue().nextToken()).isEqualTo("token-3");
    }

    @Override
    protected RouteBuilder createRouteBuilder() {
        return new RouteBuilder() {
            @Override
            public void configure() {
                String base = "aws2-transcribe://transcribe?transcribeClient=#transcribeClient&operation=";
                from("direct:noOperation").to("aws2-transcribe://transcribe?transcribeClient=#transcribeClient");
                from("direct:createVocabulary").to(base + "createVocabulary");
                from("direct:updateVocabulary").to(base + "updateVocabulary");
                from("direct:deleteVocabulary").to(base + "deleteVocabulary");
                from("direct:deleteTranscriptionJob").to(base + "deleteTranscriptionJob");
                from("direct:createVocabularyFilter").to(base + "createVocabularyFilter");
                from("direct:listVocabularyFilters").to(base + "listVocabularyFilters");
                from("direct:createLanguageModel").to(base + "createLanguageModel");
                from("direct:startMedicalTranscriptionJob").to(base + "startMedicalTranscriptionJob");
                from("direct:tagResource").to(base + "tagResource");
                from("direct:untagResource").to(base + "untagResource");
                from("direct:listTagsForResource").to(base + "listTagsForResource");
                from("direct:listTranscriptionJobs").to(base + "listTranscriptionJobs");
                from("direct:listVocabularies").to(base + "listVocabularies");
            }
        };
    }
}
