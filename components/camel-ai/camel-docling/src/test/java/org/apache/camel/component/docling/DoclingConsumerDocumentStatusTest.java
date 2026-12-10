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
package org.apache.camel.component.docling;

import java.util.List;
import java.util.Map;
import java.util.concurrent.CompletableFuture;

import ai.docling.serve.api.convert.response.ConvertDocumentResponse;
import ai.docling.serve.api.convert.response.DocumentResponse;
import ai.docling.serve.api.convert.response.ErrorItem;
import ai.docling.serve.api.convert.response.InBodyConvertDocumentResponse;
import org.apache.camel.CamelContext;
import org.apache.camel.Exchange;
import org.apache.camel.builder.RouteBuilder;
import org.apache.camel.component.mock.MockEndpoint;
import org.apache.camel.test.junit6.CamelTestSupport;
import org.junit.jupiter.api.Test;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * CAMEL-28209: the consumer emits an async conversion whose document docling-serve could not convert as a failed
 * exchange with the errors of the server, and one whose document was converted only in part with its content and the
 * document status and errors headers.
 */
class DoclingConsumerDocumentStatusTest extends CamelTestSupport {

    private static final String PAGE_TIMED_OUT = "StandardPdfPipeline: page 2 timed out";

    @Override
    protected CamelContext createCamelContext() throws Exception {
        CamelContext context = super.createCamelContext();
        // a second component, so that its consumer has tasks of its own: a consumer drains all the tasks of its component
        context.addComponent("strict-docling", new DoclingComponent());
        return context;
    }

    @Override
    protected RouteBuilder createRouteBuilder() {
        return new RouteBuilder() {
            @Override
            public void configure() {
                from("docling:onComplete?initialDelay=0&delay=100")
                        .onException(Exception.class).handled(true).to("mock:failed").end()
                        .to("mock:result");

                from("strict-docling:onComplete?failOnPartialSuccess=true&initialDelay=0&delay=100")
                        .onException(Exception.class).handled(true).to("mock:strict-failed").end()
                        .to("mock:strict-result");
            }
        };
    }

    @Test
    void emitsAFailedDocumentAsAFailedExchangeWithTheErrorsOfTheServer() throws Exception {
        MockEndpoint failed = getMockEndpoint("mock:failed");
        failed.expectedMessageCount(1);
        failed.expectedHeaderReceived(DoclingHeaders.TASK_ID, "task-failure");
        getMockEndpoint("mock:result").expectedMessageCount(0);

        pendingAsyncTasks().put("task-failure", new AsyncTaskEntry("task-failure", completed("failure", null), "markdown"));

        MockEndpoint.assertIsSatisfied(context);
        Exception caught = failed.getReceivedExchanges().get(0).getProperty(Exchange.EXCEPTION_CAUGHT, Exception.class);
        assertThat(caught).isInstanceOf(DoclingConversionException.class)
                .hasMessageContaining("failure")
                .hasMessageContaining(PAGE_TIMED_OUT);
    }

    @Test
    void emitsAPartialDocumentWithItsContentAndTheDocumentHeaders() throws Exception {
        MockEndpoint result = getMockEndpoint("mock:result");
        result.expectedBodiesReceived("# Page 1 only");
        result.expectedHeaderReceived(DoclingHeaders.DOCUMENT_STATUS, "partial_success");
        result.expectedHeaderReceived(DoclingHeaders.DOCUMENT_ERRORS, List.of(PAGE_TIMED_OUT));
        getMockEndpoint("mock:failed").expectedMessageCount(0);

        pendingAsyncTasks().put("task-partial",
                new AsyncTaskEntry("task-partial", completed("partial_success", "# Page 1 only"), "markdown"));

        MockEndpoint.assertIsSatisfied(context);
    }

    @Test
    void emitsAPartialDocumentAsAFailedExchangeWithFailOnPartialSuccess() throws Exception {
        MockEndpoint failed = getMockEndpoint("mock:strict-failed");
        failed.expectedMessageCount(1);
        failed.expectedHeaderReceived(DoclingHeaders.TASK_ID, "task-partial");
        getMockEndpoint("mock:strict-result").expectedMessageCount(0);

        context.getComponent("strict-docling", DoclingComponent.class).getPendingAsyncTasks().put("task-partial",
                new AsyncTaskEntry("task-partial", completed("partial_success", "# Page 1 only"), "markdown"));

        MockEndpoint.assertIsSatisfied(context);
        Exception caught = failed.getReceivedExchanges().get(0).getProperty(Exchange.EXCEPTION_CAUGHT, Exception.class);
        assertThat(caught).isInstanceOf(DoclingConversionException.class)
                .hasMessageContaining("partial_success")
                .hasMessageContaining(PAGE_TIMED_OUT);
    }

    private Map<String, AsyncTaskEntry> pendingAsyncTasks() {
        return context.getComponent("docling", DoclingComponent.class).getPendingAsyncTasks();
    }

    private static CompletableFuture<ConvertDocumentResponse> completed(String status, String markdown) {
        return CompletableFuture.completedFuture(InBodyConvertDocumentResponse.builder()
                .document(DocumentResponse.builder().filename("report.pdf").markdownContent(markdown).build())
                .status(status)
                .error(ErrorItem.builder()
                        .componentType("pipeline").moduleName("StandardPdfPipeline").errorMessage("page 2 timed out")
                        .build())
                .build());
    }
}
