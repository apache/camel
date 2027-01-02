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
package org.apache.camel.component.jms;

import java.util.concurrent.atomic.AtomicInteger;
import java.util.concurrent.atomic.AtomicLong;
import java.util.concurrent.locks.Lock;
import java.util.concurrent.locks.ReentrantLock;

import jakarta.jms.Destination;
import jakarta.jms.JMSException;
import jakarta.jms.Message;
import jakarta.jms.MessageListener;
import jakarta.jms.Session;

import org.apache.camel.AsyncCallback;
import org.apache.camel.AsyncProcessor;
import org.apache.camel.Exchange;
import org.apache.camel.ExchangePattern;
import org.apache.camel.Processor;
import org.apache.camel.RollbackExchangeException;
import org.apache.camel.RuntimeCamelException;
import org.apache.camel.support.AsyncProcessorConverterHelper;
import org.apache.camel.util.ObjectHelper;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.jms.core.JmsOperations;
import org.springframework.jms.listener.SessionAwareMessageListener;

import static org.apache.camel.RuntimeCamelException.wrapRuntimeCamelException;

/**
 * A JMS {@link MessageListener} which can be used to delegate processing to a Camel endpoint.
 *
 * Note that instance of this object has to be thread safe (reentrant)
 */
public class EndpointMessageListener implements SessionAwareMessageListener {
    private static final Logger LOG = LoggerFactory.getLogger(EndpointMessageListener.class);
    // the message listener that processes a message on the current thread
    private static final ThreadLocal<EndpointMessageListener> CURRENT = new ThreadLocal<>();
    private final Lock lock = new ReentrantLock();
    // the messages that this message listener is processing, and has processed
    private final AtomicInteger processing = new AtomicInteger();
    private final AtomicLong processed = new AtomicLong();
    private final JmsConsumer consumer;
    private final JmsEndpoint endpoint;
    private final AsyncProcessor processor;
    private JmsBinding binding;
    private boolean eagerLoadingOfProperties;
    private String eagerPoisonBody;
    private Object replyToDestination;
    private JmsOperations template;
    private boolean disableReplyTo;
    private boolean async;

    public EndpointMessageListener(JmsConsumer consumer, JmsEndpoint endpoint, Processor processor) {
        this.consumer = consumer;
        this.endpoint = endpoint;
        this.processor = AsyncProcessorConverterHelper.convert(processor);
    }

    @Override
    public void onMessage(Message message, Session session) throws JMSException {
        // a suspend or stop of the consumer from this thread (such as by a route policy when the exchange is done)
        // must not wait for the listener container of this message listener to stop
        EndpointMessageListener previous = CURRENT.get();
        CURRENT.set(this);
        processing.incrementAndGet();
        try {
            doOnMessage(message, session);
        } finally {
            processing.decrementAndGet();
            processed.incrementAndGet();
            if (previous == null) {
                CURRENT.remove();
            } else {
                CURRENT.set(previous);
            }
        }
    }

    /**
     * Whether this message listener is processing a message (onMessage did not return yet).
     */
    boolean isProcessing() {
        return processing.get() > 0;
    }

    /**
     * The number of messages that this message listener has processed (onMessage returned).
     */
    long getProcessed() {
        return processed.get();
    }

    /**
     * Whether the current thread processes a message in the given message listener (the message listener of a listener
     * container).
     */
    static boolean isProcessingOnCurrentThread(Object messageListener) {
        return messageListener != null && CURRENT.get() == messageListener;
    }

    private void doOnMessage(Message message, Session session) throws JMSException {
        LOG.trace("onMessage START");

        LOG.debug("{} consumer received JMS message: {}", endpoint, message);

        boolean sendReply;
        RuntimeCamelException rce;
        try {
            Object replyDestination = getReplyToDestination(message);
            // we can only send back a reply if there was a reply destination configured
            // and disableReplyTo hasn't been explicit enabled
            sendReply = replyDestination != null && !disableReplyTo;

            // we should also not send back reply to ourself if this destination and replyDestination is the same
            Destination destination = JmsMessageHelper.getJMSDestination(message);
            if (destination != null && sendReply && !endpoint.isReplyToSameDestinationAllowed()
                    && destination.equals(replyDestination)) {
                LOG.debug("JMSDestination and JMSReplyTo is the same, will skip sending a reply message to itself: {}",
                        destination);
                sendReply = false;
            }

            final Exchange exchange = createExchange(message, session, replyDestination);
            if (ObjectHelper.isNotEmpty(eagerPoisonBody) && eagerLoadingOfProperties) {
                try {
                    exchange.getIn().getBody();
                    exchange.getIn().getHeaders();
                } catch (Exception e) {
                    // any problems with eager loading then set an exception so Camel error handler can react
                    exchange.setException(e);
                    // the payload cannot be read again, so there is nothing to redeliver
                    exchange.getExchangeExtension().setRedeliveryExhausted(true);
                    String text = eagerPoisonBody;
                    try {
                        text = endpoint.getCamelContext().resolveLanguage("simple")
                                .createExpression(eagerPoisonBody).evaluate(exchange, String.class);
                    } catch (Exception t) {
                        // ignore
                    }
                    exchange.getIn().setBody(text);
                }
            } else if (eagerLoadingOfProperties) {
                exchange.getIn().getBody();
                exchange.getIn().getHeaders();
            }

            String correlationId = JmsMessageHelper.getJMSCorrelationID(message);
            if (correlationId != null) {
                LOG.debug("Received Message has JMSCorrelationID [{}]", correlationId);
            }

            // process the exchange either asynchronously or synchronous
            LOG.trace("onMessage.process START");
            EndpointMessageListenerAsyncCallback callback
                    = new EndpointMessageListenerAsyncCallback(message, exchange, endpoint, sendReply, replyDestination);

            // async is by default false, which mean we by default will process the exchange synchronously
            // to keep backwards compatible, as well ensure this consumer will pickup messages in order
            // (eg to not consume the next message before the previous has been fully processed)
            // but if end user explicit configure consumerAsync=true, then we can process the message
            // asynchronously (unless endpoint has been configured synchronous, or we use transaction)
            boolean forceSync = endpoint.getConfiguration().isSynchronous() || endpoint.isTransacted();
            if (forceSync || !isAsync()) {
                // must process synchronous if transacted or configured to do so
                if (LOG.isTraceEnabled()) {
                    LOG.trace("Processing exchange {} synchronously", exchange.getExchangeId());
                }
                try {
                    processor.process(exchange);
                } catch (Exception e) {
                    exchange.setException(e);
                } finally {
                    callback.done(true);
                }
            } else {
                // process asynchronous using the async routing engine
                if (LOG.isTraceEnabled()) {
                    LOG.trace("Processing exchange {} asynchronously", exchange.getExchangeId());
                }
                boolean sync = processor.process(exchange, callback);
                if (!sync) {
                    // will be done async so return now
                    return;
                }
            }
            // rethrow only the failure the callback decided on: an exception that was sent back as the reply
            // (transferException) is not rethrown, as a transacted session would then roll back the request
            // and the reply with it, and the request would be redelivered
            rce = callback.getFailure();

            // release back when synchronous mode
            consumer.releaseExchange(exchange, false);
        } catch (Exception e) {
            rce = wrapRuntimeCamelException(e);
        }

        // an exception occurred so rethrow to trigger rollback on JMS listener
        // the JMS listener will use the error handler to handle the uncaught exception
        if (rce != null) {
            LOG.trace("onMessage END throwing exception: {}", rce.getMessage());
            // Spring message listener container will handle uncaught exceptions
            // being thrown from this onMessage, and will us the ErrorHandler configured
            // on the JmsEndpoint to handle the exception
            throw rce;
        }

        LOG.trace("onMessage END");
    }

    /**
     * The failure of a message that expects a reply, as the listener container logs it. The exchange failed, so no
     * reply is sent: the caller waits until its requestTimeout, and its ExchangeTimedOutException cannot say why.
     */
    static String noReplyMessage(Exception cause, Object replyDestination) {
        String failure = cause.toString();
        if (failure.endsWith(".")) {
            failure = failure.substring(0, failure.length() - 1);
        }
        return failure + ". No reply is sent (JMSReplyTo " + replyDestination + "), as the exchange failed: the caller"
               + " waits until its requestTimeout and then fails with ExchangeTimedOutException. To make the caller fail"
               + " at once, reply with a message that says the request failed and check it in the caller";
    }

    /**
     * Callback task that is performed when the exchange has been processed
     */
    private final class EndpointMessageListenerAsyncCallback implements AsyncCallback {

        private final Message message;
        private final Exchange exchange;
        private final JmsEndpoint endpoint;
        private final boolean sendReply;
        private final Object replyDestination;
        private RuntimeCamelException failure;

        private EndpointMessageListenerAsyncCallback(Message message, Exchange exchange, JmsEndpoint endpoint,
                                                     boolean sendReply, Object replyDestination) {
            this.message = message;
            this.exchange = exchange;
            this.endpoint = endpoint;
            this.sendReply = sendReply;
            this.replyDestination = replyDestination;
        }

        @Override
        public void done(boolean doneSync) {
            LOG.trace("onMessage.process END");

            // Evaluate the processing of the exchange and determine if it was a success or failure
            RuntimeCamelException rce = evaluateExchangeResult();
            failure = rce;

            // Handle reply and exception
            handleReplyIfNeeded(rce);
            handleExceptionIfNeeded(rce, doneSync);

            if (!doneSync) {
                // release back when in asynchronous mode
                consumer.releaseExchange(exchange, false);
            }
        }

        /**
         * The failure to rethrow from onMessage when the exchange was done synchronously, or null when the message was
         * processed, including when the exception was sent back as the reply (transferException).
         */
        RuntimeCamelException getFailure() {
            return failure;
        }

        private RuntimeCamelException evaluateExchangeResult() {
            if (exchange.isRollbackOnly()) {
                return wrapRuntimeCamelException(new RollbackExchangeException(exchange));
            }
            if (exchange.isFailed() && exchange.getException() != null
                    && !(endpoint.isTransferException() && sendReply)) {
                if (sendReply) {
                    // no reply is sent, and the caller sees only its own timeout later: say so where this failure is logged
                    return new RuntimeCamelException(
                            noReplyMessage(exchange.getException(), replyDestination), exchange.getException());
                }
                return wrapRuntimeCamelException(exchange.getException());
            }
            return null;
        }

        private void handleReplyIfNeeded(RuntimeCamelException rce) {
            if (rce != null || !sendReply) {
                return;
            }

            org.apache.camel.Message body = null;
            Exception cause = null;

            if (exchange.isFailed() && exchange.getException() != null && endpoint.isTransferException()) {
                cause = exchange.getException();
            } else if (exchange.getPattern().isOutCapable()) {
                body = exchange.getMessage();
            }

            if (body != null || cause != null) {
                LOG.trace("onMessage.sendReply START");
                if (replyDestination instanceof Destination destination) {
                    sendReply(destination, message, exchange, body, cause);
                } else {
                    sendReply((String) replyDestination, message, exchange, body, cause);
                }
                LOG.trace("onMessage.sendReply END");
            }
        }

        private void handleExceptionIfNeeded(RuntimeCamelException rce, boolean doneSync) {
            if (rce == null) {
                return;
            }
            if (doneSync) {
                exchange.setException(rce);
            } else if (endpoint.getErrorHandler() != null) {
                endpoint.getErrorHandler().handleError(rce);
            }
        }
    }

    public Exchange createExchange(Message message, Session session, Object replyDestination) {
        Exchange exchange = consumer.createExchange(false);
        JmsBinding binding = getBinding();
        exchange.setProperty(Exchange.BINDING, binding);

        // reuse existing jms message if pooled
        org.apache.camel.Message msg = exchange.getIn();
        if (msg instanceof JmsMessage jm) {
            jm.init(exchange, message, session, getBinding());
        } else {
            exchange.setIn(new JmsMessage(exchange, message, session, getBinding()));
        }

        // lets set to an InOut if we have some kind of reply-to destination
        if (replyDestination != null && !disableReplyTo) {
            // only change pattern if not already out capable
            if (!exchange.getPattern().isOutCapable()) {
                exchange.setPattern(ExchangePattern.InOut);
            }
        }
        return exchange;
    }

    // Properties
    // -------------------------------------------------------------------------
    public JmsBinding getBinding() {
        if (binding == null) {
            binding = endpoint.getBinding();
        }
        return binding;
    }

    /**
     * Sets the binding used to convert from a Camel message to and from a JMS message
     *
     * @param binding the binding to use
     */
    public void setBinding(JmsBinding binding) {
        this.binding = binding;
    }

    public boolean isEagerLoadingOfProperties() {
        return eagerLoadingOfProperties;
    }

    public void setEagerLoadingOfProperties(boolean eagerLoadingOfProperties) {
        this.eagerLoadingOfProperties = eagerLoadingOfProperties;
    }

    public String getEagerPoisonBody() {
        return eagerPoisonBody;
    }

    public void setEagerPoisonBody(String eagerPoisonBody) {
        this.eagerPoisonBody = eagerPoisonBody;
    }

    public JmsOperations getTemplate() {
        lock.lock();
        try {
            if (template == null) {
                template = endpoint.createInOnlyTemplate();
            }
            return template;
        } finally {
            lock.unlock();
        }
    }

    public void setTemplate(JmsOperations template) {
        this.template = template;
    }

    public boolean isDisableReplyTo() {
        return disableReplyTo;
    }

    /**
     * Allows the reply-to behaviour to be disabled
     */
    public void setDisableReplyTo(boolean disableReplyTo) {
        this.disableReplyTo = disableReplyTo;
    }

    public Object getReplyToDestination() {
        return replyToDestination;
    }

    /**
     * Provides an explicit reply to destination which overrides any incoming value of {@link Message#getJMSReplyTo()}
     *
     * @param replyToDestination the destination that should be used to send replies to as either a String or
     *                           {@link jakarta.jms.Destination} type.
     */
    public void setReplyToDestination(Object replyToDestination) {
        this.replyToDestination = replyToDestination;
    }

    public boolean isAsync() {
        return async;
    }

    /**
     * Sets whether asynchronous routing is enabled.
     * <p/>
     * By default this is <tt>false</tt>. If configured as <tt>true</tt> then this listener will process the
     * {@link org.apache.camel.Exchange} asynchronous.
     */
    public void setAsync(boolean async) {
        this.async = async;
    }

    // Implementation methods
    //-------------------------------------------------------------------------

    /**
     * Strategy to determine which correlation id to use among <tt>JMSMessageID</tt> and <tt>JMSCorrelationID</tt>.
     *
     * @param  message      the JMS message
     * @return              the correlation id to use
     * @throws JMSException can be thrown
     */
    protected String determineCorrelationId(final Message message) throws JMSException {
        final String messageId = message.getJMSMessageID();
        if (endpoint.getConfiguration().isUseMessageIDAsCorrelationID()) {
            return messageId;
        }

        final String correlationId = JmsMessageHelper.getJMSCorrelationID(message);
        if (ObjectHelper.isEmpty(correlationId)) {
            // correlation id is empty so fallback to message id
            return messageId;
        } else {
            return correlationId;
        }
    }

    protected void sendReply(
            Destination replyDestination, final Message message, final Exchange exchange,
            final org.apache.camel.Message out, final Exception cause) {
        if (replyDestination == null) {
            LOG.debug("Cannot send reply message as there is no replyDestination for: {}", out);
            return;
        }
        getTemplate().send(replyDestination, session -> createMessage(message, exchange, out, cause, session));
    }

    private Message createMessage(
            Message message, Exchange exchange, org.apache.camel.Message out, Exception cause, Session session)
            throws JMSException {
        Message reply = endpoint.getBinding().makeJmsMessage(exchange, out, session, cause);
        endpoint.getBinding().setReplyDeliveryMode(reply, out);
        final String correlationID = determineCorrelationId(message);
        reply.setJMSCorrelationID(correlationID);

        if (LOG.isDebugEnabled()) {
            LOG.debug("{} sending reply JMS message [correlationId:{}]: {}", endpoint, correlationID, reply);
        }
        return reply;
    }

    protected void sendReply(
            String replyDestination, final Message message, final Exchange exchange,
            final org.apache.camel.Message out, final Exception cause) {
        if (replyDestination == null) {
            LOG.debug("Cannot send reply message as there is no replyDestination for: {}", out);
            return;
        }
        getTemplate().send(replyDestination, session -> createMessage(message, exchange, out, cause, session));
    }

    protected Object getReplyToDestination(Message message) {
        // lets send a response back if we can
        Object destination = getReplyToDestination();
        if (destination == null) {
            destination = JmsMessageHelper.getJMSReplyTo(message);
        }
        return destination;
    }

    @Override
    public String toString() {
        return "EndpointMessageListener[" + endpoint + "]";
    }
}
