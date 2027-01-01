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

import java.io.IOException;
import java.io.InputStream;
import java.util.Collection;
import java.util.HashMap;
import java.util.Iterator;
import java.util.List;
import java.util.Map;
import java.util.TreeMap;
import java.util.stream.Collectors;

import jakarta.xml.ws.Holder;
import jakarta.xml.ws.handler.MessageContext.Scope;

import javax.xml.namespace.QName;

import org.apache.camel.AsyncCallback;
import org.apache.camel.Exchange;
import org.apache.camel.InvalidPayloadException;
import org.apache.camel.RuntimeCamelException;
import org.apache.camel.component.cxf.common.CxfPayload;
import org.apache.camel.component.cxf.common.DataFormat;
import org.apache.camel.component.cxf.common.message.CxfConstants;
import org.apache.camel.support.DefaultAsyncProducer;
import org.apache.camel.support.service.ServiceHelper;
import org.apache.camel.util.ObjectHelper;
import org.apache.cxf.Bus;
import org.apache.cxf.binding.soap.model.SoapHeaderInfo;
import org.apache.cxf.endpoint.Client;
import org.apache.cxf.helpers.CastUtils;
import org.apache.cxf.jaxws.context.WrappedMessageContext;
import org.apache.cxf.message.ExchangeImpl;
import org.apache.cxf.message.Message;
import org.apache.cxf.service.model.BindingInfo;
import org.apache.cxf.service.model.BindingMessageInfo;
import org.apache.cxf.service.model.BindingOperationInfo;
import org.apache.cxf.service.model.MessagePartInfo;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

/**
 * CxfProducer binds a Camel exchange to a CXF exchange, acts as a CXF client, and sends the request to a CXF to a
 * server. Any response will be bound to Camel exchange.
 */
public class CxfProducer extends DefaultAsyncProducer {

    private static final Logger LOG = LoggerFactory.getLogger(CxfProducer.class);

    // the names of the operation headers before CxfConstants.OPERATION_NAME and OPERATION_NAMESPACE replaced them
    private static final String FORMER_OPERATION_NAME = "operationName";
    private static final String FORMER_OPERATION_NAMESPACE = "operationNamespace";

    private Client client;
    private CxfEndpoint endpoint;
    private volatile boolean formerOperationHeadersWarned;
    private volatile boolean operationNotSelectedWarned;

    /**
     * Constructor to create a CxfProducer. It will create a CXF client object.
     *
     * @param  endpoint  a CxfEndpoint that creates this producer
     * @throws Exception any exception thrown during the creation of a CXF client
     */
    public CxfProducer(CxfEndpoint endpoint) throws Exception {
        super(endpoint);
        this.endpoint = endpoint;
    }

    @Override
    protected void doStart() throws Exception {
        // failsafe as cxf may not ensure the endpoint is started (CAMEL-8956)
        ServiceHelper.startService(endpoint);

        if (client == null) {
            client = endpoint.createClient();
        }

        endpoint.getChainedCxfConfigurer().configureClient(client);
    }

    @Override
    protected void doStop() throws Exception {
        super.doStop();
        if (client != null) {
            // It will help to release the request context map
            client.destroy();
            client = null;
        }
    }

    // As the cxf client async and sync api is implement different,
    // so we don't delegate the sync process call to the async process
    @Override
    public boolean process(Exchange camelExchange, AsyncCallback callback) {
        LOG.trace("Process exchange: {} in an async way.", camelExchange);

        // Get a Contexts instance using try-with-resources to ensure that contexts are released when no longer needed
        try (var ignored = client.getContexts()) {
            // create CXF exchange
            ExchangeImpl cxfExchange = new ExchangeImpl();
            // set the Bus on the exchange in case the CXF interceptor need to access it from exchange
            cxfExchange.put(Bus.class, endpoint.getBus());

            // prepare binding operation info
            BindingOperationInfo boi = prepareBindingOperation(camelExchange, cxfExchange);

            Map<String, Object> invocationContext = new HashMap<>();
            Map<String, Object> responseContext = new HashMap<>();
            invocationContext.put(CxfConstants.RESPONSE_CONTEXT, responseContext);
            invocationContext.put(CxfConstants.REQUEST_CONTEXT, prepareRequest(camelExchange, cxfExchange));

            CxfClientCallback cxfClientCallback = new CxfClientCallback(callback, camelExchange, cxfExchange, boi, endpoint);
            // send the CXF async request
            client.invoke(cxfClientCallback, boi, getParams(endpoint, camelExchange),
                    invocationContext, cxfExchange);
            if (boi.getOperationInfo().isOneWay()) {
                callback.done(false);
            }
        } catch (Exception ex) {
            // error occurred before we had a chance to go async
            // so set exception and invoke callback true
            camelExchange.setException(ex);
            callback.done(true);
            return true;
        }
        return false;
    }

    /**
     * This processor binds Camel exchange to a CXF exchange and invokes the CXF client.
     */
    @Override
    public void process(Exchange camelExchange) throws Exception {
        LOG.trace("Process exchange: {} in sync way.", camelExchange);

        // create CXF exchange
        ExchangeImpl cxfExchange = new ExchangeImpl();
        // set the Bus on the exchange in case the CXF interceptor need to access it from exchange
        cxfExchange.put(Bus.class, endpoint.getBus());

        // prepare binding operation info
        BindingOperationInfo boi = prepareBindingOperation(camelExchange, cxfExchange);

        Map<String, Object> invocationContext = new HashMap<>();
        Map<String, Object> responseContext = new HashMap<>();
        invocationContext.put(CxfConstants.RESPONSE_CONTEXT, responseContext);
        invocationContext.put(CxfConstants.REQUEST_CONTEXT, prepareRequest(camelExchange, cxfExchange));

        // Get a Contexts instance using try-with-resources to ensure that contexts are released when no longer needed
        try (var ignored = client.getContexts()) {
            // send the CXF request
            client.invoke(boi, getParams(endpoint, camelExchange),
                    invocationContext, cxfExchange);

        } catch (Exception exception) {
            camelExchange.setException(exception);
        } finally {
            // add cookies to the cookie store
            if (endpoint.getCookieHandler() != null) {
                try {
                    Message inMessage = cxfExchange.getInMessage();
                    if (inMessage != null) {
                        Map<String, List<String>> cxfHeaders
                                = CastUtils.cast((Map<?, ?>) inMessage.get(CxfConstants.PROTOCOL_HEADERS));
                        endpoint.getCookieHandler().storeCookies(camelExchange, endpoint.getRequestUri(camelExchange),
                                cxfHeaders);
                    }
                } catch (IOException e) {
                    LOG.warn("Cannot store cookies. This exception is ignored.", e);
                }
            }

            // bind the CXF response to Camel exchange
            if (!boi.getOperationInfo().isOneWay()) {
                endpoint.getCxfBinding().populateExchangeFromCxfResponse(camelExchange, cxfExchange,
                        responseContext);
            }
        }
    }

    protected Map<String, Object> prepareRequest(Exchange camelExchange, org.apache.cxf.message.Exchange cxfExchange)
            throws Exception {

        // create invocation context
        WrappedMessageContext requestContext
                = new WrappedMessageContext(new HashMap<>(), null, Scope.APPLICATION);

        camelExchange.setProperty(Message.MTOM_ENABLED, String.valueOf(endpoint.isMtomEnabled()));

        // set data format mode in exchange
        DataFormat dataFormat = endpoint.getDataFormat();
        camelExchange.setProperty(CxfConstants.DATA_FORMAT_PROPERTY, dataFormat);
        LOG.trace("Set Camel Exchange property: {}={}", DataFormat.class.getName(), dataFormat);

        if (endpoint.isMergeProtocolHeaders()) {
            camelExchange.setProperty(CxfConstants.CAMEL_CXF_PROTOCOL_HEADERS_MERGED, Boolean.TRUE);
        }

        // set data format mode in the request context
        requestContext.put(DataFormat.class.getName(), dataFormat);

        // don't let CXF ClientImpl close the input stream
        if (dataFormat.dealias() == DataFormat.RAW) {
            cxfExchange.put(Client.KEEP_CONDUIT_ALIVE, true);
            LOG.trace("Set CXF Exchange property: {}={}", Client.KEEP_CONDUIT_ALIVE, true);
        }

        // bind the request CXF exchange
        endpoint.getCxfBinding().populateCxfRequestFromExchange(cxfExchange, camelExchange,
                requestContext);

        // add appropriate cookies from the cookie store to the protocol headers
        if (endpoint.getCookieHandler() != null) {
            try {
                Map<String, List<String>> transportHeaders
                        = CastUtils.cast((Map<?, ?>) requestContext.get(CxfConstants.PROTOCOL_HEADERS));
                boolean added;
                if (transportHeaders == null) {
                    transportHeaders = new TreeMap<>(String.CASE_INSENSITIVE_ORDER);
                    added = true;
                } else {
                    added = false;
                }
                transportHeaders
                        .putAll(endpoint.getCookieHandler().loadCookies(camelExchange, endpoint.getRequestUri(camelExchange)));
                if (added && transportHeaders.size() > 0) {
                    requestContext.put(CxfConstants.PROTOCOL_HEADERS, transportHeaders);
                }
            } catch (IOException e) {
                LOG.warn("Cannot load cookies", e);
            }
        }

        // Remove protocol headers from scopes.  Otherwise, response headers can be
        // overwritten by request headers when SOAPHandlerInterceptor tries to create
        // a wrapped message context by the copyScoped() method.
        requestContext.getScopes().remove(CxfConstants.PROTOCOL_HEADERS);

        return requestContext.getWrappedMap();
    }

    private BindingOperationInfo prepareBindingOperation(Exchange camelExchange, org.apache.cxf.message.Exchange cxfExchange) {
        // get binding operation info
        BindingOperationInfo boi = getBindingOperationInfo(camelExchange);
        ObjectHelper.notNull(boi, "BindingOperationInfo");

        // keep the message wrapper in PAYLOAD mode
        if (endpoint.getDataFormat() == DataFormat.PAYLOAD && boi.isUnwrapped()) {
            boi = boi.getWrappedOperation();
            cxfExchange.put(BindingOperationInfo.class, boi);

        }

        // store the original boi in the exchange
        camelExchange.setProperty(BindingOperationInfo.class.getName(), boi);
        LOG.trace("Set exchange property: BindingOperationInfo: {}", boi);

        // Unwrap boi before passing it to make a client call
        if (endpoint.getDataFormat() != DataFormat.PAYLOAD && !endpoint.isWrapped() && boi != null) {
            if (boi.isUnwrappedCapable()) {
                boi = boi.getUnwrappedOperation();
                LOG.trace("Unwrapped BOI {}", boi);
            }
        }
        return boi;
    }

    private void checkParameterSize(CxfEndpoint endpoint, Exchange exchange, Object[] parameters) {
        final BindingOperationInfo boi = lookupBindingOperationInfo(endpoint, exchange);
        checkWrapperObject(parameters, boi);
        final int expectMessagePartsSize = tryGetExpectMessagePartsSize(parameters, boi);
        checkOutHolderParameters(parameters, boi);

        if (parameters.length > expectMessagePartsSize) {
            // need to check the holder parameters
            final int holdersSize = computeHoldersSize(parameters);
            // need to check the soap header information
            final int soapHeadersSize = computeSoapHeadersSize(boi);

            if (isValidSize(parameters, holdersSize, expectMessagePartsSize, soapHeadersSize)) {
                throw new IllegalArgumentException(
                        "Get the wrong parameter size to invoke the out service, Expect size "
                                                   + (expectMessagePartsSize + holdersSize + soapHeadersSize)
                                                   + ", Parameter size " + parameters.length + ". The operation "
                                                   + boi.getName() + " expects the parameters " + parameterTypes(boi)
                                                   + ". Please check if the message body matches the CXFEndpoint POJO Dataformat request.");
            }
        }
    }

    /**
     * Checks that every output message part has the corresponding JAX-WS Holder in the producer request parameters. CXF
     * reserves output part index zero for the return value; HolderInInterceptor therefore reads a Holder at request
     * argument index {@code part.getIndex() - 1}.
     */
    private static void checkOutHolderParameters(Object[] parameters, BindingOperationInfo boi) {
        // The response HolderInInterceptor sees the unwrapped operation even when the request
        // is sent with wrapped=true. Validate the same output parts before invoking CXF.
        boolean wrapped = boi.isUnwrappedCapable() && !boi.isUnwrapped();
        if (wrapped) {
            boi = boi.getUnwrappedOperation();
        }
        if (boi.getOperationInfo() == null || boi.getOperationInfo().getOutput() == null) {
            return;
        }

        var operationInfo = boi.getOperationInfo();
        var input = operationInfo.getInput();
        for (MessagePartInfo part : operationInfo.getOutput().getMessageParts()) {
            // CXF's HolderInInterceptor checks non-zero output indexes with a known Java type.
            // Index zero is the return value; negative indexes are not Java parameter positions.
            if (part.getIndex() <= 0 || part.getTypeClass() == null) {
                continue;
            }

            int parameterIndex = part.getIndex() - 1;
            // With wrapped=true, the request wrapper occupies argument slot zero. An OUT
            // parameter in that Java position is returned in MessageContentsList instead.
            if (wrapped && parameterIndex == 0) {
                continue;
            }

            // INOUT parameters also have an input part at this Java argument index. A plain
            // value is valid for them; a pure OUT parameter has no matching input part.
            boolean inputParameter = input != null && input.getMessageParts().stream()
                    .anyMatch(inputPart -> inputPart.getIndex() == parameterIndex);
            if (parameterIndex >= parameters.length
                    || (!inputParameter && !(parameters[parameterIndex] instanceof Holder<?>))) {
                // A plain INOUT value is valid only when the request is unwrapped.
                // With wrapped=true, a body INOUT value comes from the wrapper.
                // A SOAP-header INOUT value is not in the wrapper and its Holder must contain the input header value.
                boolean plainValueAllowed = inputParameter && !wrapped;
                String requiredArgument = plainValueAllowed
                        ? "an argument at position " + (parameterIndex + 1)
                        : "a " + Holder.class.getName() + " at argument position " + (parameterIndex + 1);
                String advice = plainValueAllowed
                        ? ". Supply the missing argument."
                        : ". Add a new Holder<>() for this output parameter.";
                throw new IllegalArgumentException(
                        "The operation " + boi.getName() + " requires " + requiredArgument
                                                   + " for output type " + part.getTypeClass().getTypeName()
                                                   + advice);
            }
        }
    }

    /**
     * Fails when the one parameter is the request wrapper object of an operation that the producer invokes in its
     * unwrapped form (wrapped=false), and is not accepted as the parameter of the unwrapped operation.
     */
    private static void checkWrapperObject(Object[] parameters, BindingOperationInfo boi) {
        if (parameters.length != 1 || parameters[0] == null || !boi.isUnwrapped()) {
            return;
        }
        BindingMessageInfo wrappedInput = boi.getWrappedOperation().getInput();
        if (wrappedInput == null || wrappedInput.getMessageParts().isEmpty()) {
            return;
        }
        Class<?> wrapperClass = wrappedInput.getMessageParts().get(0).getTypeClass();
        if (wrapperClass == null || !wrapperClass.isInstance(parameters[0])) {
            return;
        }
        List<MessagePartInfo> parts = boi.getInput().getMessageParts();
        if (parts.size() == 1) {
            Class<?> partClass = parts.get(0).getTypeClass();
            if (partClass == null || partClass.isInstance(parameters[0])) {
                return;
            }
        }
        throw new IllegalArgumentException(
                "The message body is a " + wrapperClass.getName() + ", the request wrapper object of the operation "
                                           + boi.getName() + ", but the producer invokes the operation with its parameters "
                                           + parameterTypes(boi) + " because the wrapped option is false. Set the wrapped"
                                           + " option to true to send the wrapper object, or set the message body to the"
                                           + " parameters of the operation.");
    }

    private static String parameterTypes(BindingOperationInfo boi) {
        return boi.getInput().getMessageParts().stream()
                .map(part -> part.getTypeClass() != null
                        ? part.getTypeClass().getTypeName() : part.getName().getLocalPart())
                .collect(Collectors.joining(", ", "(", ")"));
    }

    private BindingOperationInfo lookupBindingOperationInfo(CxfEndpoint endpoint, Exchange exchange) {
        BindingOperationInfo boi = getBindingOperationInfo(exchange);
        if (boi == null) {
            throw new RuntimeCamelException("Can't find the binding operation information from camel exchange");
        }
        if (!endpoint.isWrapped()) {
            if (boi.isUnwrappedCapable()) {
                boi = boi.getUnwrappedOperation();
            }
        }
        return boi;
    }

    private static int computeSoapHeadersSize(BindingOperationInfo boi) {
        int soapHeadersSize = 0;
        BindingMessageInfo bmi = boi.getInput();
        if (bmi != null) {
            List<SoapHeaderInfo> headers = bmi.getExtensors(SoapHeaderInfo.class);
            if (headers != null) {
                soapHeadersSize = headers.size();
            }
        }
        return soapHeadersSize;
    }

    private static boolean isValidSize(Object[] parameters, int holdersSize, int expectMessagePartsSize, int soapHeadersSize) {
        return holdersSize + expectMessagePartsSize + soapHeadersSize < parameters.length;
    }

    private static int computeHoldersSize(Object[] parameters) {
        int holdersSize = 0;
        for (Object parameter : parameters) {
            if (parameter instanceof Holder) {
                holdersSize++;
            }
        }
        return holdersSize;
    }

    private static int tryGetExpectMessagePartsSize(Object[] parameters, BindingOperationInfo boi) {
        int expectMessagePartsSize = boi.getInput().getMessageParts().size();

        if (parameters.length < expectMessagePartsSize) {
            throw new IllegalArgumentException(
                    "Get the wrong parameter size to invoke the out service, Expect size "
                                               + expectMessagePartsSize + ", Parameter size " + parameters.length
                                               + ". The operation " + boi.getName() + " expects the parameters "
                                               + parameterTypes(boi)
                                               + ". Please check if the message body matches the CXFEndpoint POJO Dataformat request.");
        }
        return expectMessagePartsSize;
    }

    /**
     * Get the parameters for the web service operation
     */
    private Object[] getParams(CxfEndpoint endpoint, Exchange exchange)
            throws InvalidPayloadException {

        Object[] params = null;
        if (endpoint.getDataFormat() == DataFormat.POJO) {
            Object body = exchange.getIn().getBody();
            if (body == null) {
                params = new Object[0];
                checkOutHolderParameters(params, lookupBindingOperationInfo(endpoint, exchange));
                return params;
            }
            if (body instanceof Object[] objectArray) {
                params = objectArray;
            } else if (body instanceof Collection<?> collection) {
                // a List (or another collection) holds the parameters
                params = collection.toArray();
            } else {
                // any other body (such as a String, a byte[] or a POJO) is the one parameter,
                // and is not split into several parameters
                params = new Object[] { body };
            }
            // make sure we have the right number of parameters
            checkParameterSize(endpoint, exchange, params);

        } else if (endpoint.getDataFormat() == DataFormat.PAYLOAD) {
            params = new Object[1];
            params[0] = exchange.getIn().getMandatoryBody(CxfPayload.class);
        } else if (endpoint.getDataFormat().dealias() == DataFormat.RAW) {
            params = new Object[1];
            params[0] = exchange.getIn().getMandatoryBody(InputStream.class);
        } else if (endpoint.getDataFormat().dealias() == DataFormat.CXF_MESSAGE) {
            params = new Object[1];
            params[0] = DefaultCxfBinding.toCxfMessageBody(exchange.getIn());
        }

        if (LOG.isTraceEnabled()) {
            if (params != null) {
                for (int i = 0; i < params.length; i++) {
                    LOG.trace("params[{}] = {}", i, params[i]);
                }
            }
        }

        return params;
    }

    /**
     * <p>
     * Get operation name from header and use it to lookup and return a {@link BindingOperationInfo}.
     * </p>
     * <p>
     * CxfProducer lookups the operation name lookup with below order, and it uses the first found one which is not
     * null:
     * </p>
     * <ul>
     * <li>Using the in message header "CamelCxfOperationName".</li>
     * <li>Using the defaultOperationName option value from the CxfEndpoint.</li>
     * <li>Using the first operation that CXF returns for the service, in an order that is not defined. A WARN is logged
     * once when the service has more than one operation.</li>
     * </ul>
     * <p>
     * The headers named operationName and operationNamespace, which CamelCxfOperationName and
     * CamelCxfOperationNamespace replaced, are not read. A WARN is logged once when they are set without their
     * replacement.
     * </p>
     */
    private BindingOperationInfo getBindingOperationInfo(Exchange ex) {
        CxfEndpoint cxfEndpoint = (CxfEndpoint) this.getEndpoint();
        BindingInfo binding = client.getEndpoint().getEndpointInfo().getBinding();
        BindingOperationInfo answer = null;
        warnOnFormerOperationHeaders(ex);
        String lp = ex.getIn().getHeader(CxfConstants.OPERATION_NAME, String.class);
        if (lp == null) {
            LOG.debug("CxfProducer cannot find the {} from message header, trying with defaultOperationName",
                    CxfConstants.OPERATION_NAME);
            lp = cxfEndpoint.getDefaultOperationName();
        }
        if (lp == null) {
            LOG.debug(
                    "CxfProducer cannot find the {} from message header and there is no DefaultOperationName setting, CxfProducer will pick up the first available operation.",
                    CxfConstants.OPERATION_NAME);
            Collection<BindingOperationInfo> bois = binding.getOperations();

            Iterator<BindingOperationInfo> iter = bois.iterator();
            if (iter.hasNext()) {
                answer = iter.next();
            }
            if (bois.size() > 1 && !operationNotSelectedWarned) {
                operationNotSelectedWarned = true;
                LOG.warn("Neither the {} header nor the defaultOperationName option selects the operation, and the service"
                         + " has {} operations: the producer of endpoint {} invokes {}, the first one that CXF returns, in"
                         + " an order that is not the order of the WSDL or of the service class. Set the {} header or the"
                         + " defaultOperationName option. This is logged once.",
                        CxfConstants.OPERATION_NAME, bois.size(), endpoint, answer.getName(), CxfConstants.OPERATION_NAME);
            }

        } else {
            String ns = ex.getIn().getHeader(CxfConstants.OPERATION_NAMESPACE, String.class);
            if (ns == null) {
                ns = cxfEndpoint.getDefaultOperationNamespace();
            }
            if (ns == null) {
                ns = client.getEndpoint().getService().getName().getNamespaceURI();
                LOG.trace("Operation namespace not in header. Set it to: {}", ns);
            }

            QName qname = new QName(ns, lp);

            LOG.trace("Operation qname = {}", qname);

            answer = binding.getOperation(qname);
            if (answer == null) {
                throw new IllegalArgumentException(
                        "Can't find the BindingOperationInfo with operation name " + qname
                                                   + ". Please check the " + CxfConstants.OPERATION_NAME + " and "
                                                   + CxfConstants.OPERATION_NAMESPACE
                                                   + " headers, or the defaultOperationName and defaultOperationNamespace"
                                                   + " options. The operations of the service are "
                                                   + operationNames(binding));
            }
        }
        return answer;
    }

    private void warnOnFormerOperationHeaders(Exchange ex) {
        if (formerOperationHeadersWarned) {
            return;
        }
        String former = null;
        if (ex.getIn().getHeader(CxfConstants.OPERATION_NAME) == null
                && ex.getIn().getHeader(FORMER_OPERATION_NAME) != null) {
            former = FORMER_OPERATION_NAME;
        } else if (ex.getIn().getHeader(CxfConstants.OPERATION_NAMESPACE) == null
                && ex.getIn().getHeader(FORMER_OPERATION_NAMESPACE) != null) {
            former = FORMER_OPERATION_NAMESPACE;
        }
        if (former != null) {
            formerOperationHeadersWarned = true;
            LOG.warn("The producer of endpoint {} does not read the {} header: the operation is selected by the {} and {}"
                     + " headers (CxfConstants.OPERATION_NAME and CxfConstants.OPERATION_NAMESPACE), which replaced the {}"
                     + " and {} headers. This is logged once.",
                    endpoint, former, CxfConstants.OPERATION_NAME, CxfConstants.OPERATION_NAMESPACE, FORMER_OPERATION_NAME,
                    FORMER_OPERATION_NAMESPACE);
        }
    }

    private static List<String> operationNames(BindingInfo binding) {
        return binding.getOperations().stream().map(boi -> boi.getName().toString()).sorted().toList();
    }

    public Client getClient() {
        return client;
    }

}
