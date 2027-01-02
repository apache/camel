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
package org.apache.camel.component.aws2.sqs;

import org.apache.camel.Exchange;
import org.apache.camel.Processor;
import org.apache.camel.spi.SendDynamicAware;
import org.apache.camel.spi.annotations.SendDynamic;
import org.apache.camel.support.LanguageSupport;
import org.apache.camel.support.component.SendDynamicAwareSupport;
import org.apache.camel.util.StringHelper;
import org.apache.camel.util.URISupport;

/**
 * AWS SQS {@link SendDynamicAware} which allows to optimise the component with the toD (dynamic to) DSL. The dynamic
 * queue name is provided via the {@link Sqs2Constants#OVERRIDE_QUEUE_NAME} header, so a single static endpoint, and its
 * SQS client, can send to all the queues.
 */
@SendDynamic("aws2-sqs")
public class Sqs2SendDynamicAware extends SendDynamicAwareSupport {

    @Override
    public boolean isLenientProperties() {
        return false;
    }

    @Override
    public DynamicAwareEntry prepare(Exchange exchange, String uri, String originalUri) throws Exception {
        String queueName = parseQueueName(uri);
        String originalQueueName = parseQueueName(originalUri);
        if (queueName == null || queueName.isEmpty() || queueName.equals(originalQueueName)
                || !LanguageSupport.hasSimpleFunction(originalQueueName)) {
            // the queue name is not dynamic, or it is missing, which is reported as without this optimisation
            return null;
        }
        if (queueName.startsWith("arn:") || hasQueueUrl(uri)) {
            // an ARN also sets the region of the client, and with queueUrl the queue name is not used,
            // so these need an endpoint of their own
            return null;
        }
        return new DynamicAwareEntry(uri, originalUri, null, null);
    }

    @Override
    public String resolveStaticUri(Exchange exchange, DynamicAwareEntry entry) throws Exception {
        // use the original queue name (the text of the expression), and the rest of the uri as it was computed
        String uri = entry.getUri();
        int start = startOfQueueName(uri);
        return uri.substring(0, start) + parseQueueName(entry.getOriginalUri())
               + uri.substring(start + parseQueueName(uri).length());
    }

    @Override
    public Processor createPreProcessor(Exchange exchange, DynamicAwareEntry entry) throws Exception {
        if (exchange.getMessage().getHeader(Sqs2Constants.OVERRIDE_QUEUE_NAME) != null) {
            return null;
        }

        final String queueName = parseQueueName(entry.getUri());
        return e -> e.getMessage().setHeader(Sqs2Constants.OVERRIDE_QUEUE_NAME, queueName);
    }

    @Override
    public Processor createPostProcessor(Exchange exchange, DynamicAwareEntry entry) throws Exception {
        if (exchange.getMessage().getHeader(Sqs2Constants.OVERRIDE_QUEUE_NAME) != null) {
            // the header was set before toD, so it is not ours to remove
            return null;
        }

        // remove the header the pre processor has set, so a later send of the same exchange
        // (another toD, a loop) is not sent to this queue
        return e -> e.getMessage().removeHeader(Sqs2Constants.OVERRIDE_QUEUE_NAME);
    }

    private static boolean hasQueueUrl(String uri) throws Exception {
        String query = URISupport.extractQuery(uri);
        return query != null && URISupport.parseQuery(query).containsKey("queueUrl");
    }

    private static String parseQueueName(String uri) {
        int start = startOfQueueName(uri);
        return start == -1 ? null : StringHelper.before(uri.substring(start), "?", uri.substring(start));
    }

    private static int startOfQueueName(String uri) {
        int colon = uri.indexOf(':');
        if (colon == -1) {
            return -1;
        }
        return uri.startsWith("//", colon + 1) ? colon + 3 : colon + 1;
    }

}
