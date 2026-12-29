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

import org.apache.camel.spi.Metadata;

/**
 * Constants used in Camel AWS2 Polly module
 */
public interface Polly2Constants {
    /**
     * The operation to perform. It replaces the operation option.
     */
    @Metadata(description = "The operation to perform. It replaces the operation option.",
              javaType = "org.apache.camel.component.aws2.polly.Polly2Operations")
    String OPERATION = "CamelAwsPollyOperation";
    /**
     * The ID of the voice that speaks the text, such as Joanna, for synthesizeSpeech and startSpeechSynthesisTask. It
     * is used only when the voiceId option is not set.
     */
    @Metadata(description = "The ID of the voice that speaks the text, such as Joanna, for synthesizeSpeech and"
                            + " startSpeechSynthesisTask. It is used only when the voiceId option is not set.",
              javaType = "software.amazon.awssdk.services.polly.model.VoiceId")
    String VOICE_ID = "CamelAwsPollyVoiceId";
    /**
     * The output format of synthesizeSpeech and startSpeechSynthesisTask: mp3, ogg_vorbis, ogg_opus, pcm, mulaw, alaw,
     * or json for speech marks. It is used only when the outputFormat option is not set; when neither is set, mp3 is
     * used.
     */
    @Metadata(description = "The output format of synthesizeSpeech and startSpeechSynthesisTask: mp3, ogg_vorbis, ogg_opus,"
                            + " pcm, mulaw, alaw, or json for speech marks. It is used only when the outputFormat option"
                            + " is not set; when neither is set, mp3 is used.",
              javaType = "software.amazon.awssdk.services.polly.model.OutputFormat")
    String OUTPUT_FORMAT = "CamelAwsPollyOutputFormat";
    /**
     * Whether the text of the body is plain text (text) or SSML (ssml), for synthesizeSpeech and
     * startSpeechSynthesisTask. It is used only when the textType option is not set; when neither is set, text is used.
     */
    @Metadata(description = "Whether the text of the body is plain text (text) or SSML (ssml), for synthesizeSpeech and"
                            + " startSpeechSynthesisTask. It is used only when the textType option is not set; when"
                            + " neither is set, text is used.",
              javaType = "software.amazon.awssdk.services.polly.model.TextType")
    String TEXT_TYPE = "CamelAwsPollyTextType";
    /**
     * The sample rate of the audio in Hz, such as 16000, for synthesizeSpeech and startSpeechSynthesisTask. It is used
     * only when the sampleRate option is not set.
     */
    @Metadata(description = "The sample rate of the audio in Hz, such as 16000, for synthesizeSpeech and"
                            + " startSpeechSynthesisTask. It is used only when the sampleRate option is not set.",
              javaType = "String")
    String SAMPLE_RATE = "CamelAwsPollySampleRate";
    /**
     * The engine: standard, neural, long-form or generative. It is the engine of synthesizeSpeech and
     * startSpeechSynthesisTask, and the filter of describeVoices. It is used only when the engine option is not set.
     */
    @Metadata(description = "The engine: standard, neural, long-form or generative. It is the engine of synthesizeSpeech and"
                            + " startSpeechSynthesisTask, and the filter of describeVoices. It is used only when the"
                            + " engine option is not set.",
              javaType = "software.amazon.awssdk.services.polly.model.Engine")
    String ENGINE = "CamelAwsPollyEngine";
    /**
     * A language code such as en-US: the language of a bilingual voice for synthesizeSpeech and
     * startSpeechSynthesisTask, and the filter of describeVoices. It is used only when the languageCode option is not
     * set.
     */
    @Metadata(description = "A language code such as en-US: the language of a bilingual voice for synthesizeSpeech and"
                            + " startSpeechSynthesisTask, and the filter of describeVoices. It is used only when the"
                            + " languageCode option is not set.",
              javaType = "String")
    String LANGUAGE_CODE = "CamelAwsPollyLanguageCode";
    /**
     * A comma-separated list of up to 5 names of pronunciation lexicons to apply during synthesizeSpeech and
     * startSpeechSynthesisTask. It is used only when the lexiconNames option is not set.
     */
    @Metadata(description = "A comma-separated list of up to 5 names of pronunciation lexicons to apply during"
                            + " synthesizeSpeech and startSpeechSynthesisTask. It is used only when the lexiconNames"
                            + " option is not set.",
              javaType = "String")
    String LEXICON_NAMES = "CamelAwsPollyLexiconNames";
    /**
     * The name of the pronunciation lexicon for getLexicon, putLexicon and deleteLexicon. It is used only when the
     * lexiconName option is not set.
     */
    @Metadata(description = "The name of the pronunciation lexicon for getLexicon, putLexicon and deleteLexicon. It is used"
                            + " only when the lexiconName option is not set.",
              javaType = "String")
    String LEXICON_NAME = "CamelAwsPollyLexiconName";
    /**
     * The pronunciation lexicon that putLexicon stores, as a PLS XML document. It is used only when the lexiconContent
     * option is not set; when neither is set, the body is used.
     */
    @Metadata(description = "The pronunciation lexicon that putLexicon stores, as a PLS XML document. It is used only when"
                            + " the lexiconContent option is not set; when neither is set, the body is used.",
              javaType = "String")
    String LEXICON_CONTENT = "CamelAwsPollyLexiconContent";
    /**
     * The ID of a speech synthesis task. startSpeechSynthesisTask sets it to the ID of the task it started, and
     * getSpeechSynthesisTask reads it when the taskId option is not set.
     */
    @Metadata(description = "The ID of a speech synthesis task. startSpeechSynthesisTask sets it to the ID of the task it"
                            + " started, and getSpeechSynthesisTask reads it when the taskId option is not set.",
              javaType = "String")
    String TASK_ID = "CamelAwsPollyTaskId";
    /**
     * The name of the Amazon S3 bucket in which startSpeechSynthesisTask stores the output file. It is used only when
     * the s3Bucket option is not set.
     */
    @Metadata(description = "The name of the Amazon S3 bucket in which startSpeechSynthesisTask stores the output file. It"
                            + " is used only when the s3Bucket option is not set.",
              javaType = "String")
    String S3_BUCKET = "CamelAwsPollyS3Bucket";
    /**
     * The prefix of the Amazon S3 key of the output file of startSpeechSynthesisTask. It is used only when the
     * s3KeyPrefix option is not set.
     */
    @Metadata(description = "The prefix of the Amazon S3 key of the output file of startSpeechSynthesisTask. It is used only"
                            + " when the s3KeyPrefix option is not set.",
              javaType = "String")
    String S3_KEY_PREFIX = "CamelAwsPollyS3KeyPrefix";
    /**
     * The ARN of the Amazon SNS topic for the status notifications of a task of startSpeechSynthesisTask. It is used
     * only when the snsTopicArn option is not set.
     */
    @Metadata(description = "The ARN of the Amazon SNS topic for the status notifications of a task of"
                            + " startSpeechSynthesisTask. It is used only when the snsTopicArn option is not set.",
              javaType = "String")
    String SNS_TOPIC_ARN = "CamelAwsPollySnsTopicArn";
    /**
     * The content type of the output that synthesizeSpeech returns, such as audio/mpeg for mp3, audio/ogg for
     * ogg_vorbis and ogg_opus, audio/pcm for pcm, or application/x-json-stream for speech marks.
     */
    @Metadata(description = "The content type of the output that synthesizeSpeech returns, such as audio/mpeg for mp3,"
                            + " audio/ogg for ogg_vorbis and ogg_opus, audio/pcm for pcm, or application/x-json-stream for"
                            + " speech marks.",
              javaType = "String")
    String CONTENT_TYPE = "CamelAwsPollyContentType";
    /**
     * The number of characters that Amazon Polly synthesized for synthesizeSpeech.
     */
    @Metadata(description = "The number of characters that Amazon Polly synthesized for synthesizeSpeech.",
              javaType = "Integer")
    String REQUEST_CHARACTERS = "CamelAwsPollyRequestCharacters";
    /**
     * The token of the next page for the describeVoices, listLexicons and listSpeechSynthesisTasks operations. It is in
     * and out: when set, it is sent as the next token of the request, and after the call it holds the next token of the
     * response, or it is removed when the response has none, which is the last page. Remove it before calling a
     * different list operation.
     */
    @Metadata(description = "The token of the next page for the describeVoices, listLexicons and listSpeechSynthesisTasks operations. "
                            + "It is in and out: when set, it is sent as the next token of the request, and after the call it holds the "
                            + "next token of the response, or it is removed when the response has none, which is the last page. "
                            + "Remove it before calling a different list operation.",
              javaType = "String")
    String NEXT_TOKEN = "CamelAwsPollyNextToken";
}
