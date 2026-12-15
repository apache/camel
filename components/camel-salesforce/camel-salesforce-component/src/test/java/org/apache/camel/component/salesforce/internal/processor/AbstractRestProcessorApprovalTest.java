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
package org.apache.camel.component.salesforce.internal.processor;

import java.io.InputStream;
import java.util.Arrays;
import java.util.Collections;
import java.util.HashMap;
import java.util.Map;

import org.apache.camel.AsyncCallback;
import org.apache.camel.CamelContext;
import org.apache.camel.Exchange;
import org.apache.camel.Message;
import org.apache.camel.component.salesforce.SalesforceComponent;
import org.apache.camel.component.salesforce.SalesforceEndpoint;
import org.apache.camel.component.salesforce.SalesforceEndpointConfig;
import org.apache.camel.component.salesforce.api.SalesforceException;
import org.apache.camel.component.salesforce.api.dto.approval.ApprovalRequest;
import org.apache.camel.component.salesforce.api.dto.approval.ApprovalRequest.Action;
import org.apache.camel.component.salesforce.api.dto.approval.ApprovalRequests;
import org.apache.camel.component.salesforce.internal.client.RestClient;
import org.apache.camel.impl.DefaultCamelContext;
import org.apache.camel.support.DefaultExchange;
import org.apache.camel.support.DefaultMessage;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.fail;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.spy;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;

public class AbstractRestProcessorApprovalTest {

    static class TestRestProcessor extends AbstractRestProcessor {

        RestClient client;

        TestRestProcessor() throws SalesforceException {
            this(endpoint(), mock(RestClient.class));
        }

        TestRestProcessor(final SalesforceEndpoint endpoint, final RestClient client) {
            super(endpoint, client, Collections.emptyMap());
            this.client = client;
        }

        static SalesforceComponent component() {
            return new SalesforceComponent();
        }

        static SalesforceEndpointConfig configuration() {
            return new SalesforceEndpointConfig();
        }

        static SalesforceEndpoint endpoint() {
            return new SalesforceEndpoint(notUsed(), component(), configuration(), notUsed(), notUsed());
        }

        @Override
        protected InputStream getRequestStream(final Exchange exchange) throws SalesforceException {
            return null;
        }

        @Override
        protected InputStream getRequestStream(final Message in, final Object object) throws SalesforceException {
            return null;
        }

        @Override
        protected void processRequest(final Exchange exchange) throws SalesforceException {
        }

        @Override
        protected void processResponse(
                final Exchange exchange, final InputStream responseEntity, final Map<String, String> headers,
                final SalesforceException ex,
                final AsyncCallback callback) {
        }

        @Override
        protected void processStreamResultResponse(
                Exchange exchange, InputStream responseEntity, Map<String, String> headers, SalesforceException ex,
                AsyncCallback callback) {

        }
    }

    private static <T> T notUsed() {
        return null;
    }

    static ApprovalRequest requestWithComment(final String comment) {
        final ApprovalRequest approvalRequest = new ApprovalRequest();
        approvalRequest.setComments(comment);

        return approvalRequest;
    }

    @Test
    public void shouldApplyTemplateToRequestFromBody() throws SalesforceException {
        final ApprovalRequest template = new ApprovalRequest();
        template.setActionType(Action.Submit);

        final ApprovalRequest approvalRequest = new ApprovalRequest();
        approvalRequest.setComments("it should be me");

        final TestRestProcessor processor = sendBodyAndHeader(approvalRequest, template);

        verify(processor).getRequestStream(any(Message.class),
                eq(new ApprovalRequests(approvalRequest.applyTemplate(template))));
    }

    @Test
    public void shouldApplyTemplateToRequestsFromBody() throws SalesforceException {
        final ApprovalRequest template = new ApprovalRequest();
        template.setActionType(Action.Submit);

        final ApprovalRequest approvalRequest1 = new ApprovalRequest();
        approvalRequest1.setComments("it should be me first");

        final ApprovalRequest approvalRequest2 = new ApprovalRequest();
        approvalRequest2.setComments("it should be me second");

        final TestRestProcessor processor = sendBodyAndHeader(Arrays.asList(approvalRequest1, approvalRequest2), template);

        verify(processor).getRequestStream(any(Message.class),
                eq(new ApprovalRequests(
                        Arrays.asList(approvalRequest1.applyTemplate(template), approvalRequest2.applyTemplate(template)))));
    }

    @Test
    public void shouldComplainIfNoHeaderGivenOrBodyIsEmptyIterable() {
        try {
            sendBodyAndHeader(Collections.EMPTY_LIST, null);
            fail("SalesforceException should be thrown");
        } catch (final SalesforceException e) {
            assertEquals("Missing approval parameter in header or ApprovalRequest or List of ApprovalRequests body",
                    e.getMessage(), "Exception should be about not giving a body or a header");
        }
    }

    @Test
    public void shouldComplainIfNoHeaderOrBodyIsGiven() {
        try {
            sendBodyAndHeader(null, null);
            fail("SalesforceException should be thrown");
        } catch (final SalesforceException e) {
            assertEquals("Missing approval parameter in header or ApprovalRequest or List of ApprovalRequests body",
                    e.getMessage(), "Exception should be about not giving a body or a header");
        }
    }

    @Test
    public void shouldFetchApprovalRequestFromBody() throws SalesforceException {
        final ApprovalRequest approvalRequest = new ApprovalRequest();
        approvalRequest.setComments("it should be me");

        final TestRestProcessor processor = sendBody(approvalRequest);

        verify(processor).getRequestStream(any(Message.class), eq(new ApprovalRequests(approvalRequest)));
    }

    @Test
    public void shouldFetchApprovalRequestFromHeader() throws SalesforceException {
        final ApprovalRequest request = new ApprovalRequest();
        request.setComments("hi there");
        final TestRestProcessor processor = sendBodyAndHeader(null, request);

        verify(processor).getRequestStream(any(Message.class), eq(new ApprovalRequests(request)));
    }

    @Test
    public void shouldFetchApprovalRequestFromHeaderEvenIfBodyIsDefinedButNotConvertable() throws SalesforceException {
        final ApprovalRequest request = new ApprovalRequest();
        request.setComments("hi there");

        final TestRestProcessor processor = sendBodyAndHeaders("Nothing to see here", request,
                Collections.singletonMap("approval.ContextId", "context-id"));

        final ApprovalRequest combined = new ApprovalRequest();
        combined.setComments("hi there");
        combined.setContextId("context-id");

        verify(processor).getRequestStream(any(Message.class), eq(new ApprovalRequests(combined)));
    }

    @Test
    public void shouldFetchApprovalRequestsFromBody() throws SalesforceException {
        final ApprovalRequest approvalRequest1 = new ApprovalRequest();
        approvalRequest1.setComments("it should be me first");

        final ApprovalRequest approvalRequest2 = new ApprovalRequest();
        approvalRequest2.setComments("it should be me second");

        final TestRestProcessor processor = sendBody(Arrays.asList(approvalRequest1, approvalRequest2));

        verify(processor).getRequestStream(any(Message.class),
                eq(new ApprovalRequests(Arrays.asList(approvalRequest1, approvalRequest2))));
    }

    @Test
    public void shouldFetchApprovalRequestsFromMultiplePropertiesInMessageHeaders() throws SalesforceException {
        final Map<String, Object> headers = new HashMap<>();
        headers.put("approval.ContextId", "contextId");

        final TestRestProcessor processor = sendBodyAndHeaders(notUsed(), notUsed(), headers);

        final ApprovalRequest request = new ApprovalRequest();
        request.setContextId("contextId");

        verify(processor).getRequestStream(any(Message.class), eq(new ApprovalRequests(request)));
    }

    @Test
    public void shouldHonorPriorities() throws SalesforceException {
        final ApprovalRequest template = new ApprovalRequest();
        template.setComments("third priority");

        final ApprovalRequest body = new ApprovalRequest();
        body.setComments("first priority");

        final Map<String, Object> headers = Collections.singletonMap("approval.Comments", "second priority");

        final TestRestProcessor processor1 = sendBodyAndHeaders(null, template, null);

        verify(processor1).getRequestStream(any(Message.class), eq(new ApprovalRequests(requestWithComment("third priority"))));

        final TestRestProcessor processor2 = sendBodyAndHeaders(null, template, headers);
        verify(processor2).getRequestStream(any(Message.class),
                eq(new ApprovalRequests(requestWithComment("second priority"))));

        final TestRestProcessor processor3 = sendBodyAndHeaders(body, template, headers);
        verify(processor3).getRequestStream(any(Message.class), eq(new ApprovalRequests(requestWithComment("first priority"))));
    }

    @Test
    public void endpointTemplateShouldPreserveSkipEntryCriteriaTrue() throws SalesforceException {
        // Regression guard for CAMEL-28015 bug 2: the original fix used
        // new ApprovalRequest().applyTemplate(r) for the copy, but applyTemplate() cannot copy
        // the primitive boolean field skipEntryCriteria when it is true: the fresh object has
        // skipEntryCriteria=false, which is not null, so the template value of true is never applied.
        // The fix replaces applyTemplate() with copy() which copies all fields directly.
        final SalesforceEndpointConfig config = TestRestProcessor.configuration();
        final ApprovalRequest endpointTemplate = new ApprovalRequest();
        endpointTemplate.setSkipEntryCriteria(true);
        config.setApproval(endpointTemplate);

        final SalesforceEndpoint endpoint = new SalesforceEndpoint(
                notUsed(), TestRestProcessor.component(), config,
                notUsed(), notUsed());
        final TestRestProcessor processor = spy(new TestRestProcessor(endpoint, mock(RestClient.class)));

        final CamelContext context = new DefaultCamelContext();
        final Exchange exchange = new DefaultExchange(context);
        exchange.setIn(new DefaultMessage(context));

        processor.processApproval(exchange, notUsed());

        final ApprovalRequest expected = new ApprovalRequest();
        expected.setSkipEntryCriteria(true);

        verify(processor).getRequestStream(any(Message.class), eq(new ApprovalRequests(expected)));
    }

    @Test
    public void approvalTemplateFromEndpointConfigShouldNotBleedAcrossExchanges() throws SalesforceException {
        // Reproduce CAMEL-28015 bug 2: processApprovalHeaderValues() used to mutate the ApprovalRequest
        // object returned from the shared endpoint config map, so the first exchange's approval.* headers
        // would bleed into subsequent exchanges processed by the same endpoint.

        // Build an endpoint whose config has an approval template with a fixed action type.
        final SalesforceEndpointConfig config = TestRestProcessor.configuration();
        final ApprovalRequest endpointTemplate = new ApprovalRequest();
        endpointTemplate.setActionType(Action.Submit);
        config.setApproval(endpointTemplate);

        final SalesforceEndpoint endpoint = new SalesforceEndpoint(
                notUsed(), TestRestProcessor.component(), config,
                notUsed(), notUsed());
        final TestRestProcessor processor = spy(new TestRestProcessor(endpoint, mock(RestClient.class)));

        // Exchange 1: adds a comment via approval.Comments header.
        final CamelContext context = new DefaultCamelContext();
        final Exchange exchange1 = new DefaultExchange(context);
        final Message msg1 = new DefaultMessage(context);
        msg1.setHeaders(Collections.singletonMap("approval.Comments", "exchange-one-comment"));
        exchange1.setIn(msg1);

        processor.processApproval(exchange1, notUsed());

        // Exchange 2: no approval.* headers — must NOT inherit exchange 1's comment.
        final Exchange exchange2 = new DefaultExchange(context);
        final Message msg2 = new DefaultMessage(context);
        exchange2.setIn(msg2);

        processor.processApproval(exchange2, notUsed());

        // Exchange 2 must only have the endpoint template's actionType, not exchange 1's comment.
        final ApprovalRequest expectedForExchange2 = new ApprovalRequest();
        expectedForExchange2.setActionType(Action.Submit);

        verify(processor, times(1))
                .getRequestStream(any(Message.class), eq(new ApprovalRequests(expectedForExchange2)));
    }

    TestRestProcessor sendBody(final Object body) throws SalesforceException {
        return sendBodyAndHeader(body, null);
    }

    TestRestProcessor sendBodyAndHeader(final Object body, final ApprovalRequest template) throws SalesforceException {
        return sendBodyAndHeaders(body, template, Collections.emptyMap());
    }

    TestRestProcessor sendBodyAndHeaders(final Object body, final ApprovalRequest template, final Map<String, Object> headers)
            throws SalesforceException {
        final TestRestProcessor processor = spy(new TestRestProcessor());

        final CamelContext context = new DefaultCamelContext();
        final Exchange exchange = new DefaultExchange(context);

        final Message message = new DefaultMessage(context);
        if (headers != null) {
            message.setHeaders(headers);
        }
        message.setHeader(SalesforceEndpointConfig.APPROVAL, template);

        message.setBody(body);

        exchange.setIn(message);

        processor.processApproval(exchange, notUsed());

        return processor;
    }
}
