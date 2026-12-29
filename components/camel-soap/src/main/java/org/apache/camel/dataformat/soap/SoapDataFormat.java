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
package org.apache.camel.dataformat.soap;

import java.io.IOException;
import java.io.OutputStream;
import java.util.ArrayList;
import java.util.List;

import jakarta.xml.bind.JAXBContext;
import jakarta.xml.bind.JAXBElement;
import jakarta.xml.bind.JAXBException;
import jakarta.xml.bind.JAXBIntrospector;
import jakarta.xml.ws.Holder;

import javax.xml.namespace.QName;

import org.apache.camel.Exchange;
import org.apache.camel.Message;
import org.apache.camel.converter.jaxb.JaxbDataFormat;
import org.apache.camel.dataformat.soap.name.ElementNameStrategy;
import org.apache.camel.dataformat.soap.name.ServiceInterfaceStrategy;
import org.apache.camel.dataformat.soap.name.TypeNameStrategy;
import org.apache.camel.spi.BodyType;
import org.apache.camel.spi.BodyType.Carrier;
import org.apache.camel.spi.BodyTypes;
import org.apache.camel.spi.Metadata;
import org.apache.camel.spi.annotations.Dataformat;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import static org.apache.camel.dataformat.soap.SoapConstants.SOAP_METHOD_NAME;

/**
 * Data format supporting SOAP 1.1 and 1.2.
 */
@Dataformat("soap")
@Metadata(excludeProperties = "library,instanceClass,contentTypeFormat,defaultInstance")
@BodyTypes(marshalIn = @BodyType(value = Carrier.POJO, dependsOn = "elementNameStrategy",
                                 description = "A JAXB object whose class has @XmlType with a name, written as the one element"
                                               + " of the SOAP body; text fails. When the exchange has a caught exception"
                                               + " (onException, doCatch), a SOAP fault of it is written instead"),
           marshalOut = @BodyType(value = Carrier.STREAM, format = "xml",
                                  description = "The SOAP envelope in the stream cache, or a byte array when stream caching is"
                                                + " off"),
           unmarshalIn = @BodyType(value = { Carrier.TEXT, Carrier.BYTES, Carrier.STREAM, Carrier.FILE, Carrier.POJO },
                                   format = "xml",
                                   description = "A SOAP envelope of the version: text, bytes, a stream, a file, a DOM"
                                                 + " Document, a DOMSource or a StreamSource"),
           unmarshalOut = @BodyType(value = { Carrier.POJO, Carrier.NULL },
                                    description = "The JAXB object of the first element of the SOAP body, with the SOAP headers"
                                                  + " in the org.apache.camel.dataformat.soap.UNMARSHALLED_HEADER_LIST header."
                                                  + " No body when the SOAP body is empty or a fault, which becomes the"
                                                  + " exception of the exchange"))
public class SoapDataFormat extends JaxbDataFormat {

    public static final String SOAP_UNMARSHALLED_HEADER_LIST = "org.apache.camel.dataformat.soap.UNMARSHALLED_HEADER_LIST";

    private static final Logger LOG = LoggerFactory.getLogger(SoapDataFormat.class);

    private SoapDataFormatAdapter adapter;
    private ElementNameStrategy elementNameStrategy;
    private boolean ignoreUnmarshalledHeaders;
    private String version;

    /**
     * Remember to set the context path when using this constructor
     */
    public SoapDataFormat() {
    }

    /**
     * Initialize with JAXB context path
     */
    public SoapDataFormat(String contextPath) {
        super(contextPath);
    }

    /**
     * Initialize the data format. The serviceInterface is necessary to determine the element name and namespace of the
     * element inside the soap body when marshalling
     */
    public SoapDataFormat(String contextPath, ElementNameStrategy elementNameStrategy) {
        this(contextPath);
        this.elementNameStrategy = elementNameStrategy;
    }

    @Override
    public String getDataFormatName() {
        return "soap";
    }

    @Override
    protected void doStart() throws Exception {
        if (elementNameStrategy == null) {
            elementNameStrategy = new TypeNameStrategy();
        }
        if ("1.2".equals(version)) {
            LOG.debug("Using SOAP 1.2 adapter");
            adapter = new Soap12DataFormatAdapter(this);
        } else {
            LOG.debug("Using SOAP 1.1 adapter");
            adapter = new Soap11DataFormatAdapter(this);
        }
        super.doStart();
    }

    /**
     * Marshal inputObjects to SOAP xml. If the exchange or message has an EXCEPTION_CAUGTH property or header then
     * instead of the object the exception is marshaled.
     *
     * To determine the name of the top level xml elements the elementNameStrategy is used.
     */
    @Override
    public void marshal(Exchange exchange, Object inputObject, OutputStream stream) throws IOException {
        String soapAction = getSoapActionFromExchange(exchange);
        Object envelope = adapter.doMarshal(exchange, inputObject, stream, soapAction);

        // and continue in super
        super.marshal(exchange, envelope, stream);
    }

    /**
     * Create body content from a non Exception object. So the interface should be in doc lit bare style.
     *
     * @param  inputObject object to be put into the SOAP body
     * @param  soapAction  for name resolution
     * @return             JAXBElement for the body content
     */
    protected List<Object> createContentFromObject(
            final Object inputObject, String soapAction) {
        List<Object> bodyParts = new ArrayList<>();
        bodyParts.add(inputObject);

        List<Object> bodyElements = new ArrayList<>();
        for (Object bodyObj : bodyParts) {
            QName name = elementNameStrategy.findQNameForSoapActionOrType(soapAction, bodyObj.getClass());
            if (name == null) {
                LOG.warn("Could not find QName for class {}", bodyObj.getClass().getName());
            } else {
                bodyElements.add(getElement(bodyObj, name));
            }
        }

        return bodyElements;
    }

    @SuppressWarnings({ "rawtypes", "unchecked" })
    private JAXBElement<?> getElement(Object fromObj, QName name) {
        Object value;

        // In the case of a parameter, the class of the value of the holder class
        // is used for the mapping rather than the holder class itself.
        if (fromObj instanceof Holder) {
            Holder holder = (Holder) fromObj;
            value = holder.value;
            if (null == value) {
                return null;
            }
        } else {
            value = fromObj;
        }

        return new JAXBElement(name, value.getClass(), value);
    }

    /**
     * Unmarshal a given SOAP xml stream and return the content of the SOAP body
     */
    @Override
    public Object unmarshal(Exchange exchange, Object body) throws Exception {
        String soapAction = getSoapActionFromExchange(exchange);

        // Determine the method name for an eventual BeanProcessor in the route
        if (soapAction != null && elementNameStrategy instanceof ServiceInterfaceStrategy) {
            ServiceInterfaceStrategy strategy = (ServiceInterfaceStrategy) elementNameStrategy;
            String methodName = strategy.getMethodForSoapAction(soapAction);
            exchange.getOut().setHeader(SOAP_METHOD_NAME, methodName);
        }

        // Store soap action for an eventual later marshal step.
        // This is necessary as the soap action in the message may get lost on the way
        if (soapAction != null) {
            exchange.setProperty(SoapConstants.SOAP_ACTION, soapAction);
        }

        Object unmarshalledObject = super.unmarshal(exchange, body);
        Object rootObject = JAXBIntrospector.getValue(unmarshalledObject);

        // the adapters work on the unmarshalled object and do not read the body again, so they get no stream of it
        return adapter.doUnmarshal(exchange, null, rootObject);
    }

    private String getSoapActionFromExchange(Exchange exchange) {
        Message inMessage = exchange.getIn();
        String soapAction = inMessage.getHeader(SoapConstants.SOAP_ACTION, String.class);
        if (soapAction == null) {
            soapAction = inMessage.getHeader("SOAPAction", String.class);
            if (soapAction != null && soapAction.startsWith("\"")) {
                soapAction = soapAction.substring(1, soapAction.length() - 1);
            }
        }
        if (soapAction == null) {
            soapAction = exchange.getProperty(SoapConstants.SOAP_ACTION, String.class);
        }
        return soapAction;
    }

    /**
     * Added the generated SOAP package to the JAXB context so Soap datatypes are available
     */
    @Override
    protected JAXBContext createContext() throws JAXBException {
        if (getContextPath() != null) {
            try {
                return JAXBContext.newInstance(adapter.getSoapPackageName() + ":" + getContextPath());
            } catch (JAXBException e) {
                throw new JAXBException(
                        "Cannot create the SOAP JAXBContext for contextPath: " + getContextPath()
                                        + ". Reason: " + e
                                        + ". Check that each package has an ObjectFactory class or a jaxb.index file.",
                        e);
            }
        } else {
            LOG.warn("The SOAP data format has no contextPath and no JAXBContext, so it does not know the SOAP envelope"
                     + " classes. Set contextPath to a package with an ObjectFactory or a jaxb.index file, or configure a"
                     + " JAXBContext that includes the SOAP envelope package.");
            return JAXBContext.newInstance();
        }
    }

    public ElementNameStrategy getElementNameStrategy() {
        return elementNameStrategy;
    }

    public void setElementNameStrategy(ElementNameStrategy nameStrategy) {
        this.elementNameStrategy = nameStrategy;
    }

    public boolean isIgnoreUnmarshalledHeaders() {
        return ignoreUnmarshalledHeaders;
    }

    public void setIgnoreUnmarshalledHeaders(boolean ignoreUnmarshalledHeaders) {
        this.ignoreUnmarshalledHeaders = ignoreUnmarshalledHeaders;
    }

    public String getVersion() {
        return version;
    }

    public void setVersion(String version) {
        this.version = version;
    }

}
