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
package org.apache.camel.component.jira.producer;

import java.io.File;
import java.io.InputStream;
import java.net.URI;

import com.atlassian.jira.rest.client.api.IssueRestClient;
import com.atlassian.jira.rest.client.api.JiraRestClient;
import org.apache.camel.Exchange;
import org.apache.camel.InvalidPayloadException;
import org.apache.camel.WrappedFile;
import org.apache.camel.component.jira.JiraEndpoint;
import org.apache.camel.support.DefaultProducer;

import static org.apache.camel.component.jira.JiraConstants.FILE_NAME;

public class AttachFileProducer extends DefaultProducer {
    public AttachFileProducer(JiraEndpoint endpoint) {
        super(endpoint);
    }

    @Override
    public void process(Exchange exchange) throws InvalidPayloadException {
        String issueKey = JiraIssueKeys.requireIssueKey(exchange,
                "Missing exchange input header named 'CamelJiraIssueKey', it should specify the issue key to attach a file.");

        // check for java.io.File first before using input stream for file content
        InputStream is = null;
        String name = null;
        File file = null;
        Object body = exchange.getIn().getBody();
        if (body instanceof File fileBody) {
            file = fileBody;
        } else {
            WrappedFile<?> wf = exchange.getIn().getBody(WrappedFile.class);
            if (wf != null && wf.getFile() instanceof File) {
                file = (File) wf.getFile();
            }
        }
        if (file == null) {
            is = exchange.getIn().getMandatoryBody(InputStream.class);
            name = exchange.getIn().getHeader(FILE_NAME, exchange.getMessage().getMessageId(), String.class);
        }

        JiraEndpoint endpoint = (JiraEndpoint) getEndpoint();
        JiraRestClient client = endpoint.getClient();
        IssueRestClient issueClient = client.getIssueClient();
        // read the issue first, so that an issue that does not exist fails the exchange
        issueClient.getIssue(issueKey).claim();
        URI attachmentsUri = JiraIssueUris.attachmentsUri(endpoint.getConfiguration().getJiraUrl(), issueKey);
        // wait for the result, so that the body is read before the exchange continues (it may be closed or deleted
        // when the exchange is done), and a request that Jira rejects fails the exchange
        if (file != null) {
            issueClient.addAttachments(attachmentsUri, file).claim();
        } else {
            issueClient.addAttachment(attachmentsUri, is, name).claim();
        }
    }
}
