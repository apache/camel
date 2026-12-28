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
package org.apache.camel.component.cxf.jaxrs;

import java.lang.reflect.Method;
import java.util.concurrent.atomic.AtomicBoolean;

import jakarta.ws.rs.WebApplicationException;
import jakarta.ws.rs.core.HttpHeaders;
import jakarta.ws.rs.core.Request;
import jakarta.ws.rs.core.Response;
import jakarta.ws.rs.core.SecurityContext;
import jakarta.ws.rs.core.UriInfo;

import org.apache.camel.AsyncCallback;
import org.apache.camel.ExchangePattern;
import org.apache.camel.ExchangeTimedOutException;
import org.apache.camel.RuntimeCamelException;
import org.apache.cxf.continuations.Continuation;
import org.apache.cxf.continuations.ContinuationProvider;
import org.apache.cxf.jaxrs.JAXRSInvoker;
import org.apache.cxf.jaxrs.impl.HttpHeadersImpl;
import org.apache.cxf.jaxrs.impl.RequestImpl;
import org.apache.cxf.jaxrs.impl.SecurityContextImpl;
import org.apache.cxf.jaxrs.impl.UriInfoImpl;
import org.apache.cxf.jaxrs.model.OperationResourceInfo;
import org.apache.cxf.message.Exchange;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

public class CxfRsInvoker extends JAXRSInvoker {
    private static final Logger LOG = LoggerFactory.getLogger(CxfRsInvoker.class);
    private static final String SUSPENDED = "org.apache.camel.component.cxf.jaxrs.suspend";
    private static final String COMPLETED = "org.apache.camel.component.cxf.jaxrs.completed";
    private final CxfRsConsumer cxfRsConsumer;
    private final CxfRsEndpoint endpoint;

    public CxfRsInvoker(CxfRsEndpoint endpoint, CxfRsConsumer consumer) {
        this.endpoint = endpoint;
        this.cxfRsConsumer = consumer;
    }

    @Override
    protected Object performInvocation(
            Exchange cxfExchange, final Object serviceObject, Method method,
            Object[] paramArray)
            throws Exception {
        OperationResourceInfo ori = cxfExchange.get(OperationResourceInfo.class);
        // a sub resource locator only returns the sub resource, whose method is invoked next (and checked then)
        Continuation continuation = null;
        if (!ori.isSubResourceLocator()) {
            continuation = endpoint.isSynchronous() ? null : getContinuation(cxfExchange);
            // a resumed continuation belongs to a request that is in flight and must complete
            if ((continuation == null || continuation.isNew()) && cxfRsConsumer.isSuspendingOrSuspended()) {
                // a suspended consumer (suspended route, graceful shutdown) does not accept new requests, like the
                // HTTP consumers, which answer 503 (a response rather than an exception, which CXF logs with its
                // stack trace)
                LOG.debug("Consumer suspended, cannot service request");
                return Response.status(Response.Status.SERVICE_UNAVAILABLE).build();
            }
        }
        Object response = null;
        if (endpoint.isPerformInvocation()) {
            response = super.performInvocation(cxfExchange, serviceObject, method, paramArray);
        }
        paramArray = insertExchange(method, paramArray, cxfExchange);
        if (ori.isSubResourceLocator()) {
            // don't delegate the sub resource locator call to camel processor
            return method.invoke(serviceObject, paramArray);
        }
        if (continuation != null) {
            LOG.trace("Calling the Camel async processors.");
            return asyncInvoke(cxfExchange, method, paramArray, continuation, response);
        } else {
            LOG.trace("Calling the Camel sync processors.");
            return syncInvoke(cxfExchange, method, paramArray, response);
        }
    }

    private Continuation getContinuation(Exchange cxfExchange) {
        ContinuationProvider provider
                = (ContinuationProvider) cxfExchange.getInMessage().get(ContinuationProvider.class.getName());
        return provider == null ? null : provider.getContinuation();
    }

    private Object asyncInvoke(
            Exchange cxfExchange, Method method,
            Object[] paramArray, final Continuation continuation, Object response)
            throws Exception {
        synchronized (continuation) {
            if (continuation.isNew()) {
                final org.apache.camel.Exchange camelExchange = prepareExchange(cxfExchange, method, paramArray, response);
                // we want to handle the UoW
                cxfRsConsumer.createUoW(camelExchange);
                LOG.trace("Suspending continuation of exchangeId: {}", camelExchange.getExchangeId());
                // guard so exactly one of {timeout, async completion} owns the response and UoW lifecycle
                final AtomicBoolean completed = new AtomicBoolean(false);
                cxfExchange.put(COMPLETED, completed);
                // The continuation could be called before the suspend is called
                continuation.suspend(endpoint.getContinuationTimeout());
                cxfExchange.put(SUSPENDED, Boolean.TRUE);
                continuation.setObject(camelExchange);
                cxfRsConsumer.getAsyncProcessor().process(camelExchange, new AsyncCallback() {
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
                                cxfRsConsumer.doneUoW(camelExchange);
                            }
                        }
                    }
                });
                return null;
            }
            if (!continuation.isTimeout() && continuation.isResumed()) {
                cxfExchange.put(SUSPENDED, Boolean.FALSE);
                org.apache.camel.Exchange camelExchange = (org.apache.camel.Exchange) continuation.getObject();
                try {
                    return returnResponse(cxfExchange, camelExchange);
                } catch (Exception ex) {
                    cxfRsConsumer.doneUoW(camelExchange);
                    throw ex;
                }
            } else {
                if (continuation.isTimeout() || !continuation.isPending()) {
                    AtomicBoolean completed = (AtomicBoolean) cxfExchange.get(COMPLETED);
                    if (completed != null && completed.compareAndSet(false, true)) {
                        cxfExchange.put(SUSPENDED, Boolean.FALSE);
                        org.apache.camel.Exchange camelExchange = (org.apache.camel.Exchange) continuation.getObject();
                        camelExchange
                                .setException(new ExchangeTimedOutException(
                                        camelExchange, endpoint.getContinuationTimeout(),
                                        "to the continuationTimeout of the cxfrs consumer: set continuationTimeout"
                                                                                          + " on the endpoint (0 for no timeout)"));
                        try {
                            Object result = returnResponse(cxfExchange, camelExchange);
                            // detach so UnitOfWorkCloserInterceptor won't close UoW;
                            // the late async callback will close it after the worker finishes
                            cxfExchange.put(org.apache.camel.Exchange.class, null);
                            return result;
                        } catch (Exception ex) {
                            cxfExchange.put(org.apache.camel.Exchange.class, null);
                            cxfRsConsumer.doneUoW(camelExchange);
                            throw ex;
                        }
                    }
                }
            }
        }
        return null;
    }

    private Object syncInvoke(
            Exchange cxfExchange, Method method,
            Object[] paramArray,
            Object response)
            throws Exception {
        final org.apache.camel.Exchange camelExchange = prepareExchange(cxfExchange, method, paramArray, response);
        // we want to handle the UoW
        cxfRsConsumer.createUoW(camelExchange);

        try {
            cxfRsConsumer.getProcessor().process(camelExchange);
        } catch (Exception exception) {
            camelExchange.setException(exception);
        }

        try {
            return returnResponse(cxfExchange, camelExchange);
        } catch (Exception ex) {
            cxfRsConsumer.doneUoW(camelExchange);
            throw ex;
        }
    }

    private org.apache.camel.Exchange prepareExchange(
            Exchange cxfExchange, Method method,
            Object[] paramArray, Object response) {
        ExchangePattern ep = ExchangePattern.InOut;
        if (method.getReturnType() == Void.TYPE || method.getReturnType() == Void.class) {
            ep = ExchangePattern.InOnly;
        }
        final org.apache.camel.Exchange camelExchange = endpoint.createExchange(ep);
        //needs access in MessageObserver/Interceptor to close the UnitOfWork
        cxfExchange.put(org.apache.camel.Exchange.class, camelExchange);

        if (response != null) {
            camelExchange.getOut().setBody(response);
        }
        CxfRsBinding binding = endpoint.getBinding();
        binding.populateExchangeFromCxfRsRequest(cxfExchange, camelExchange, method, paramArray);

        // REVISIT: It can be done inside a binding but a propagateContext would need to be passed along as
        // the CXF in message property. Question: where should this property name be set up ?
        if (endpoint.isPropagateContexts()) {
            camelExchange.setProperty(UriInfo.class.getName(), new UriInfoImpl(cxfExchange.getInMessage()));
            camelExchange.setProperty(Request.class.getName(), new RequestImpl(cxfExchange.getInMessage()));
            camelExchange.setProperty(HttpHeaders.class.getName(), new HttpHeadersImpl(cxfExchange.getInMessage()));
            camelExchange.setProperty(SecurityContext.class.getName(), new SecurityContextImpl(cxfExchange.getInMessage()));
        }

        return camelExchange;
    }

    private Object returnResponse(Exchange cxfExchange, org.apache.camel.Exchange camelExchange) throws Exception {
        if (camelExchange.getException() != null) {
            Throwable exception = camelExchange.getException();
            Object result = null;
            if (exception instanceof RuntimeCamelException) {
                // Unwrap the RuntimeCamelException
                if (exception.getCause() != null) {
                    exception = exception.getCause();
                }
            }
            if (exception instanceof WebApplicationException webApplicationException) {
                result = webApplicationException.getResponse();
                if (result != null) {
                    return result;
                } else {
                    throw webApplicationException;
                }
            }
            //CAMEL-7357 throw out other exception to make sure the ExceptionMapper work
        }
        return endpoint.getBinding().populateCxfRsResponseFromExchange(camelExchange, cxfExchange);
    }

}
