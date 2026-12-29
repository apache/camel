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
package org.apache.camel.component.cxf.jaxws;

import java.lang.reflect.Method;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.concurrent.atomic.AtomicBoolean;

import jakarta.xml.ws.WebFault;

import javax.xml.namespace.QName;
import javax.xml.transform.dom.DOMSource;

import org.w3c.dom.Document;
import org.w3c.dom.Element;
import org.w3c.dom.Node;
import org.w3c.dom.NodeList;

import org.apache.camel.AsyncCallback;
import org.apache.camel.ExchangePattern;
import org.apache.camel.ExchangeTimedOutException;
import org.apache.camel.Processor;
import org.apache.camel.SSLContextParametersAware;
import org.apache.camel.Suspendable;
import org.apache.camel.component.cxf.common.CxfBinding;
import org.apache.camel.component.cxf.common.CxfPayload;
import org.apache.camel.component.cxf.common.DataFormat;
import org.apache.camel.component.cxf.common.UnitOfWorkCloserInterceptor;
import org.apache.camel.component.cxf.common.message.CxfConstants;
import org.apache.camel.support.DefaultConsumer;
import org.apache.camel.support.jsse.SSLContextParameters;
import org.apache.camel.util.ObjectHelper;
import org.apache.cxf.binding.soap.SoapFault;
import org.apache.cxf.continuations.Continuation;
import org.apache.cxf.continuations.ContinuationProvider;
import org.apache.cxf.endpoint.Server;
import org.apache.cxf.frontend.ServerFactoryBean;
import org.apache.cxf.interceptor.Fault;
import org.apache.cxf.logging.FaultListener;
import org.apache.cxf.message.Exchange;
import org.apache.cxf.message.FaultMode;
import org.apache.cxf.message.Message;
import org.apache.cxf.phase.Phase;
import org.apache.cxf.service.invoker.Invoker;
import org.apache.cxf.service.model.BindingOperationInfo;
import org.apache.cxf.ws.addressing.ContextUtils;
import org.apache.cxf.ws.addressing.EndpointReferenceType;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

/**
 * A Consumer of exchanges for a service in CXF. CxfConsumer acts a CXF service to receive requests, convert them, and
 * forward them to Camel route for processing. It is also responsible for converting and sending back responses to CXF
 * client.
 */
public class CxfConsumer extends DefaultConsumer implements Suspendable {

    private static final Logger LOG = LoggerFactory.getLogger(CxfConsumer.class);
    // skips the default logging of a fault by CXF
    private static final FaultListener NO_FAULT_LOGGING = (exception, description, message) -> false;

    private Server server;
    private CxfEndpoint cxfEndpoint;

    public CxfConsumer(final CxfEndpoint endpoint, Processor processor) {
        super(endpoint, processor);
        cxfEndpoint = endpoint;
    }

    @Override
    public boolean isHostedService() {
        return true;
    }

    protected Server createServer() throws Exception {
        ServerFactoryBean svrBean = cxfEndpoint.createServerFactoryBean();
        svrBean.setInvoker(new CxfConsumerInvoker(cxfEndpoint));
        final Server ret = svrBean.create();
        // apply the server configurers: the custom cxfConfigurer, and the ones of the endpoint options (WS-Security)
        cxfEndpoint.getChainedCxfConfigurer().configureServer(ret);
        ret.getEndpoint().getEndpointInfo().setProperty("serviceClass", cxfEndpoint.getServiceClass());
        if (ObjectHelper.isNotEmpty(cxfEndpoint.getPublishedEndpointUrl())) {
            ret.getEndpoint().getEndpointInfo().setProperty("publishedEndpointUrl", cxfEndpoint.getPublishedEndpointUrl());
        }

        // setup the UnitOfWorkCloserInterceptor for OneWayMessageProcessor
        ret.getEndpoint().getInInterceptors().add(new UnitOfWorkCloserInterceptor(Phase.POST_INVOKE, true));
        // close the UnitOfWork normally
        ret.getEndpoint().getOutInterceptors().add(new UnitOfWorkCloserInterceptor());
        // close the UnitOfWork in case of Fault
        ret.getEndpoint().getOutFaultInterceptors().add(new UnitOfWorkCloserInterceptor());
        return ret;
    }

    public Server getServer() {
        return server;
    }

    @Override
    protected void doStart() throws Exception {
        super.doStart();
        warnProducerOnlyOptions();
        if (server == null) {
            server = createServer();
        }
        server.start();
    }

    // the TLS configurers of the endpoint only configure the client: on a consumer these options have no effect
    private void warnProducerOnlyOptions() {
        List<String> options = new ArrayList<>();
        SSLContextParameters ssl = cxfEndpoint.getSslContextParameters();
        // the global parameters are set on every endpoint of the component, and not by the user on this consumer
        boolean global = cxfEndpoint.getComponent() instanceof SSLContextParametersAware aware
                && ssl == aware.retrieveGlobalSslContextParameters();
        if (ssl != null && !global) {
            options.add("sslContextParameters");
        }
        if (cxfEndpoint.getHostnameVerifier() != null) {
            options.add("hostnameVerifier");
        }
        if (!options.isEmpty()) {
            LOG.warn("The consumer of {} does not use the option(s) {}: only the producer does."
                     + " Configure TLS for the consumer on the CXF HTTP engine, or on the embedded HTTP server.",
                    cxfEndpoint, String.join(", ", options));
        }
    }

    @Override
    protected void doStop() throws Exception {
        if (server != null) {
            server.stop();
            server.destroy();
            server = null;
        }
        super.doStop();
    }

    private EndpointReferenceType getReplyTo(Object o) {
        try {
            return (EndpointReferenceType) o.getClass().getMethod("getReplyTo").invoke(o);
        } catch (Exception t) {
            throw new Fault(t);
        }
    }

    protected boolean isAsyncInvocationSupported(Exchange cxfExchange) {
        Message cxfMessage = cxfExchange.getInMessage();
        Object addressingProperties = cxfMessage.get(CxfConstants.WSA_HEADERS_INBOUND);
        if (addressingProperties != null
                && !ContextUtils.isGenericAddress(getReplyTo(addressingProperties))) {
            //it's decoupled endpoint, so already switch thread and
            //use executors, which means underlying transport won't
            //be block, so we shouldn't rely on continuation in
            //this case, as the SuspendedInvocationException can't be
            //caught by underlying transport. So we should use the SyncInvocation this time
            return false;
        }
        // we assume it should support AsyncInvocation out of box
        return true;
    }

    private class CxfConsumerInvoker implements Invoker {

        private static final String COMPLETED = "org.apache.camel.component.cxf.jaxws.completed";
        private static final String MUTED_FAULT_MESSAGE = "Exchange processing failed";
        private static final String SOAP11_ENVELOPE_NS = "http://schemas.xmlsoap.org/soap/envelope/";
        private static final String SOAP12_ENVELOPE_NS = "http://www.w3.org/2003/05/soap-envelope";

        private final CxfEndpoint endpoint;

        CxfConsumerInvoker(CxfEndpoint endpoint) {
            this.endpoint = endpoint;
        }

        // we receive a CXF request when this method is called
        @Override
        public Object invoke(Exchange cxfExchange, Object o) {
            LOG.trace("Received CXF Request: {}", cxfExchange);
            Continuation continuation;
            if (!endpoint.isSynchronous() && isAsyncInvocationSupported(cxfExchange)
                    && (continuation = getContinuation(cxfExchange)) != null) {
                // a resumed continuation belongs to a request that is in flight and must complete
                if (continuation.isNew()) {
                    rejectIfSuspended(cxfExchange);
                }
                LOG.trace("Calling the Camel async processors.");
                return asyncInvoke(cxfExchange, continuation);
            } else {
                rejectIfSuspended(cxfExchange);
                LOG.trace("Calling the Camel sync processors.");
                return syncInvoke(cxfExchange);
            }
        }

        // a suspended consumer (suspended route, graceful shutdown) does not accept new requests, like the HTTP
        // consumers, which answer 503
        private void rejectIfSuspended(Exchange cxfExchange) {
            if (isSuspendingOrSuspended()) {
                LOG.debug("Consumer suspended, cannot service request");
                // CXF logs a fault it does not expect at WARN level with its stack trace (PhaseInterceptorChain),
                // unless a FaultListener of the message says otherwise: a rejected request is expected while
                // suspended (e.g. every request during a graceful shutdown under load), so it is only logged above
                Message in = cxfExchange.getInMessage();
                if (in != null) {
                    in.put(FaultListener.class.getName(), NO_FAULT_LOGGING);
                }
                Fault fault = new Fault(new IllegalStateException("Service unavailable: the consumer is suspended"));
                fault.setStatusCode(503);
                throw fault;
            }
        }

        // NOTE this code cannot work with CXF 2.2.x and JMSContinuation
        // as it doesn't break out the interceptor chain when we call it
        private Object asyncInvoke(Exchange cxfExchange, final Continuation continuation) {
            LOG.trace("asyncInvoke continuation: {}", continuation);
            synchronized (continuation) {
                if (continuation.isNew()) {
                    final org.apache.camel.Exchange camelExchange = prepareCamelExchange(cxfExchange);

                    LOG.trace("Suspending continuation of exchangeId: {}", camelExchange.getExchangeId());

                    // guard so exactly one of {timeout, async completion} owns the response and UoW lifecycle
                    final AtomicBoolean completed = new AtomicBoolean(false);
                    cxfExchange.put(COMPLETED, completed);

                    // The continuation could be called before the suspend is called
                    continuation.suspend(cxfEndpoint.getContinuationTimeout());

                    continuation.setObject(camelExchange);

                    // use the asynchronous API to process the exchange
                    getAsyncProcessor().process(camelExchange, new AsyncCallback() {
                        public void done(boolean doneSync) {
                            // make sure the continuation resume will not be called before the suspend method in other thread
                            synchronized (continuation) {
                                if (completed.compareAndSet(false, true)) {
                                    LOG.trace("Resuming continuation of exchangeId: {}", camelExchange.getExchangeId());
                                    // resume processing after both, sync and async callbacks
                                    continuation.resume();
                                } else {
                                    // timeout already sent the response; close the UoW now that the worker has finished
                                    LOG.trace("Timeout already handled response for exchangeId: {}; closing UoW",
                                            camelExchange.getExchangeId());
                                    CxfConsumer.this.doneUoW(camelExchange);
                                }
                            }
                        }
                    });

                } else if (!continuation.isTimeout() && continuation.isResumed()) {
                    org.apache.camel.Exchange camelExchange = (org.apache.camel.Exchange) continuation.getObject();
                    try {
                        setResponseBack(cxfExchange, camelExchange);
                    } catch (Exception ex) {
                        CxfConsumer.this.doneUoW(camelExchange);
                        throw ex;
                    }

                } else if (continuation.isTimeout() || !continuation.isResumed() && !continuation.isPending()) {
                    AtomicBoolean completed = (AtomicBoolean) cxfExchange.get(COMPLETED);
                    if (completed != null && completed.compareAndSet(false, true)) {
                        org.apache.camel.Exchange camelExchange = (org.apache.camel.Exchange) continuation.getObject();
                        try {
                            if (!continuation.isPending()) {
                                camelExchange.setException(
                                        new ExchangeTimedOutException(
                                                camelExchange, cxfEndpoint.getContinuationTimeout(),
                                                "to the continuationTimeout of the cxf consumer: set continuationTimeout"
                                                                                                     + " on the endpoint (0 for no timeout)"));
                            }
                            setResponseBack(cxfExchange, camelExchange);
                            // detach so UnitOfWorkCloserInterceptor won't close UoW;
                            // the late async callback will close it after the worker finishes
                            cxfExchange.put(org.apache.camel.Exchange.class, null);
                        } catch (Exception ex) {
                            cxfExchange.put(org.apache.camel.Exchange.class, null);
                            CxfConsumer.this.doneUoW(camelExchange);
                            throw ex;
                        }
                    }
                }
            }
            return null;
        }

        private Continuation getContinuation(Exchange cxfExchange) {
            ContinuationProvider provider
                    = (ContinuationProvider) cxfExchange.getInMessage().get(ContinuationProvider.class.getName());
            Continuation continuation = provider == null ? null : provider.getContinuation();
            // Make sure we don't return the JMSContinuation, as it doesn't support the Continuation we wants
            // Don't want to introduce the dependency of cxf-rt-transprot-jms here.
            // NOTE: The class dependency has to be included at compilation time by the user, so, we cannot use instanceof operator.
            if (continuation != null
                    && continuation.getClass().getName().equals("org.apache.cxf.transport.jms.continuations.JMSContinuation")) { // NOSONAR
                return null;
            } else {
                return continuation;
            }
        }

        private Object syncInvoke(Exchange cxfExchange) {
            org.apache.camel.Exchange camelExchange = prepareCamelExchange(cxfExchange);
            try {
                try {
                    LOG.trace("Processing +++ START +++");
                    // send Camel exchange to the target processor
                    getProcessor().process(camelExchange);
                } catch (Exception e) {
                    throw new Fault(e);
                }

                LOG.trace("Processing +++ END +++");
                setResponseBack(cxfExchange, camelExchange);
            } catch (Exception ex) {
                doneUoW(camelExchange);
                throw ex;
            }
            // response should have been set in outMessage's content
            return null;
        }

        private org.apache.camel.Exchange prepareCamelExchange(Exchange cxfExchange) {
            // get CXF binding
            CxfEndpoint endpoint = (CxfEndpoint) getEndpoint();
            CxfBinding binding = endpoint.getCxfBinding();

            // create a Camel exchange, the default MEP is InOut
            org.apache.camel.Exchange camelExchange = endpoint.createExchange();
            //needs access in MessageObserver/Interceptor to close the UnitOfWork
            cxfExchange.put(org.apache.camel.Exchange.class, camelExchange);

            DataFormat dataFormat = endpoint.getDataFormat();

            BindingOperationInfo boi = cxfExchange.getBindingOperationInfo();
            // make sure the "boi" is remained as wrapped in PAYLOAD mode
            if (boi != null && dataFormat == DataFormat.PAYLOAD && boi.isUnwrapped()) {
                boi = boi.getWrappedOperation();
                cxfExchange.put(BindingOperationInfo.class, boi);
            }

            if (boi != null) {
                camelExchange.setProperty(BindingOperationInfo.class.getName(), boi);
                LOG.trace("Set exchange property: BindingOperationInfo: {}", boi);
                // set the message exchange pattern with the boi
                if (boi.getOperationInfo().isOneWay()) {
                    camelExchange.setPattern(ExchangePattern.InOnly);
                }
            } else {
                if (cxfEndpoint.getExchangePattern().equals(ExchangePattern.InOnly)) {
                    camelExchange.setPattern(ExchangePattern.InOnly);
                }
            }

            // set data format mode in Camel exchange
            camelExchange.setProperty(CxfConstants.DATA_FORMAT_PROPERTY, dataFormat);
            LOG.trace("Set Exchange property: {}={}", DataFormat.class.getName(), dataFormat);

            camelExchange.setProperty(Message.MTOM_ENABLED, String.valueOf(endpoint.isMtomEnabled()));

            if (endpoint.isMergeProtocolHeaders()) {
                camelExchange.setProperty(CxfConstants.CAMEL_CXF_PROTOCOL_HEADERS_MERGED, Boolean.TRUE);
            }
            // bind the CXF request into a Camel exchange
            binding.populateExchangeFromCxfRequest(cxfExchange, camelExchange);
            // extract the jakarta.xml.ws header
            Map<String, Object> context = new HashMap<>();
            binding.extractJaxWsContext(cxfExchange, context);
            // put the context into camelExchange
            camelExchange.setProperty(CxfConstants.JAXWS_CONTEXT, context);

            // we want to handle the UoW
            try {
                CxfConsumer.this.createUoW(camelExchange);
            } catch (Exception e) {
                LOG.error("Error processing request", e);
                throw new Fault(e);
            }
            return camelExchange;
        }

        @SuppressWarnings("unchecked")
        private void setResponseBack(Exchange cxfExchange, org.apache.camel.Exchange camelExchange) {
            CxfEndpoint endpoint = (CxfEndpoint) getEndpoint();
            CxfBinding binding = endpoint.getCxfBinding();

            ((DefaultCxfBinding) binding).populateCxfHeaderFromCamelExchangeBeforeCheckError(camelExchange, cxfExchange);
            checkFailure(camelExchange, cxfExchange);

            binding.populateCxfResponseFromExchange(camelExchange, cxfExchange);

            // check failure again as fault could be discovered by converter
            checkFailure(camelExchange, cxfExchange);

            // copy the headers jakarta.xml.ws header back
            binding.copyJaxWsContext(cxfExchange, (Map<String, Object>) camelExchange.getProperty(CxfConstants.JAXWS_CONTEXT));
        }

        private void checkFailure(org.apache.camel.Exchange camelExchange, Exchange cxfExchange) throws Fault {
            // an exception set on the exchange is a route failure; one carried in the body is a fault the route
            // chose to return, and stays part of the contract either way
            final Throwable routeFailure = camelExchange.getException();
            final Throwable t = routeFailure != null ? routeFailure : extractFromBody(camelExchange);

            if (t != null) {
                cxfExchange.getInMessage().put(FaultMode.class, FaultMode.UNCHECKED_APPLICATION_FAULT);
                if (t instanceof Fault fault) {
                    handleFault(cxfExchange, fault);
                } else if (routeFailure != null && isMuted(t)) {
                    buildFaultFromThrowable(mutedThrowable());
                } else {
                    // This is not a CXF Fault. Build the CXF Fault manually.
                    buildFaultFromThrowable(t);
                }

            }
        }

        /**
         * Only an <em>undeclared</em> route failure is muted. An exception the service contract declares - annotated
         * {@code @WebFault} - is what a SOAP client is written against, so suppressing it would break the contract
         * rather than protect anything.
         */
        private boolean isMuted(Throwable t) {
            return ((CxfEndpoint) getEndpoint()).isMuteException()
                    && t.getClass().getAnnotation(WebFault.class) == null;
        }

        /**
         * Carries no class name, no message and no stack trace of the route's exception: CXF copies the message into
         * the SOAP faultstring, and can be configured to put the stack trace in the fault detail.
         */
        private static Throwable mutedThrowable() {
            Exception muted = new Exception(MUTED_FAULT_MESSAGE);
            muted.setStackTrace(new StackTraceElement[0]);
            return muted;
        }

        private static void buildFaultFromThrowable(Throwable t) {
            Fault fault = new Fault(t);
            if (fault.getMessage() == null) {
                // The Fault has no Message. This is the case if it has
                // no message, for example was a NullPointerException.
                fault.setMessage(t.getClass().getSimpleName());
            }
            WebFault faultAnnotation = t.getClass().getAnnotation(WebFault.class);
            Object faultInfo = null;
            try {
                Method method = t.getClass().getMethod("getFaultInfo");
                faultInfo = method.invoke(t, new Object[0]);
            } catch (Exception e) {
                // do nothing here
            }
            if (faultAnnotation != null && faultInfo == null) {
                // t has a JAX-WS WebFault annotation, which describes
                // in detail the Web Service Fault that should be thrown. Add the
                // detail.
                handleFaultAnnotation(fault, faultAnnotation);
            }

            throw fault;
        }

        private static void handleFaultAnnotation(Fault fault, WebFault faultAnnotation) {
            Element detail = fault.getOrCreateDetail();
            Element faultDetails = detail.getOwnerDocument()
                    .createElementNS(faultAnnotation.targetNamespace(), faultAnnotation.name());
            detail.appendChild(faultDetails);
        }

        private static void handleFault(Exchange cxfExchange, Fault t) {
            cxfExchange.getInMessage().put(FaultMode.class, FaultMode.CHECKED_APPLICATION_FAULT);
            throw t;
        }

        /**
         * SOAP faults can be stored as exceptions as message body (to be backwards compatible).
         */
        private static Throwable extractFromBody(org.apache.camel.Exchange camelExchange) {
            Object body = camelExchange.getMessage().getBody();
            if (body instanceof Throwable throwable) {
                return throwable;
            } else if (body instanceof CxfPayload<?> payload) {
                // Check if the CxfPayload contains a SOAP Fault element set directly as body
                return extractFaultFromPayload(payload);
            } else if (camelExchange.getProperty(CxfConstants.DATA_FORMAT_PROPERTY, DataFormat.class) == DataFormat.PAYLOAD) {
                // the binding converts the body into a CxfPayload only for the response it writes, so a SOAP Fault
                // element in a String or DOM body is detected here
                return extractFault(faultElementCandidate(camelExchange, body));
            }
            return null;
        }

        /**
         * The root element of a String or DOM body that may be a SOAP Fault. A String is only parsed when it mentions a
         * Fault in a SOAP envelope namespace, and a stream is never read here, as that would consume it.
         */
        private static Element faultElementCandidate(org.apache.camel.Exchange camelExchange, Object body) {
            Node node = null;
            if (body instanceof Node n) {
                node = n;
            } else if (body instanceof DOMSource source) {
                node = source.getNode();
            } else if (body instanceof String text && text.contains("Fault")
                    && (text.contains(SOAP11_ENVELOPE_NS) || text.contains(SOAP12_ENVELOPE_NS))) {
                node = camelExchange.getContext().getTypeConverter().tryConvertTo(Document.class, camelExchange, text);
            }
            if (node instanceof Document document) {
                return document.getDocumentElement();
            }
            return node instanceof Element element ? element : null;
        }

        /**
         * Detects a SOAP Fault element inside a CxfPayload body and converts it to a proper SoapFault. This handles the
         * case where a route sets a CxfPayload containing a raw {@code <soap:Fault>} XML element directly on the
         * message body, ensuring it is routed through CXF's standard fault handling path rather than the normal
         * response path.
         */
        private static SoapFault extractFaultFromPayload(CxfPayload<?> payload) {
            List<Element> elements = payload.getBody();
            if (elements == null || elements.size() != 1) {
                return null;
            }
            return extractFault(elements.get(0));
        }

        /**
         * Converts a SOAP 1.1 or 1.2 Fault element to a SoapFault, or returns null when the element is no SOAP Fault.
         */
        private static SoapFault extractFault(Element element) {
            if (element == null || !"Fault".equals(element.getLocalName())) {
                return null;
            }
            String nsUri = element.getNamespaceURI();
            if (!SOAP11_ENVELOPE_NS.equals(nsUri) && !SOAP12_ENVELOPE_NS.equals(nsUri)) {
                return null;
            }

            // Extract faultcode, faultstring, and detail from the Fault element
            String faultString = null;
            QName faultCode = null;
            Element detail = null;

            NodeList children = element.getChildNodes();
            for (int i = 0; i < children.getLength(); i++) {
                Node child = children.item(i);
                if (child.getNodeType() != Node.ELEMENT_NODE) {
                    continue;
                }
                Element childElem = (Element) child;
                String localName = childElem.getLocalName();
                if ("faultcode".equals(localName) || "Code".equals(localName)) {
                    faultCode = parseFaultCode(childElem);
                } else if ("faultstring".equals(localName) || "Reason".equals(localName)) {
                    faultString = childElem.getTextContent();
                } else if ("detail".equals(localName) || "Detail".equals(localName)) {
                    detail = childElem;
                }
            }

            if (faultCode == null) {
                faultCode = new QName(nsUri, "Server");
            }
            SoapFault fault = new SoapFault(faultString != null ? faultString : "", faultCode);
            if (detail != null) {
                fault.setDetail(detail);
            }
            return fault;
        }

        private static QName parseFaultCode(Element codeElement) {
            String codeText = codeElement.getTextContent();
            if (codeText == null || codeText.isBlank()) {
                return null;
            }
            codeText = codeText.trim();
            int colonIndex = codeText.indexOf(':');
            if (colonIndex > 0) {
                String prefix = codeText.substring(0, colonIndex);
                String localPart = codeText.substring(colonIndex + 1);
                // Look up from codeElement (not faultElement) so that namespace declarations
                // on the <faultcode>/<Code> element itself are also visible
                String namespaceURI = codeElement.lookupNamespaceURI(prefix);
                if (namespaceURI != null) {
                    return new QName(namespaceURI, localPart, prefix);
                }
                return new QName("", localPart, prefix);
            }
            return new QName("", codeText);
        }

    }
}
