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
package org.apache.camel.component.springldap;

import javax.naming.directory.SearchControls;

import org.apache.camel.Category;
import org.apache.camel.Consumer;
import org.apache.camel.Processor;
import org.apache.camel.Producer;
import org.apache.camel.spi.BodyType;
import org.apache.camel.spi.BodyType.Carrier;
import org.apache.camel.spi.BodyTypes;
import org.apache.camel.spi.Metadata;
import org.apache.camel.spi.UriEndpoint;
import org.apache.camel.spi.UriParam;
import org.apache.camel.spi.UriPath;
import org.apache.camel.support.DefaultEndpoint;
import org.springframework.ldap.core.LdapTemplate;

/**
 * Search, add, modify and delete entries of an LDAP directory, and authenticate users against it, through a Spring LDAP
 * LdapTemplate.
 */
@UriEndpoint(firstVersion = "2.11.0", scheme = "spring-ldap", title = "Spring LDAP", syntax = "spring-ldap:templateName",
             producerOnly = true, category = { Category.SECURITY })
@BodyTypes(producerIn = @BodyType(value = Carrier.MAP,
                                  description = "A Map of the parameters of the operation: dn (ignored when the context source"
                                                + " has a base DN, the operation then acts on the base DN), filter for search"
                                                + " and authenticate, attributes (an Attributes) for bind, password for"
                                                + " authenticate, modificationItems (a ModificationItem array) for"
                                                + " modify_attributes, and function and request for function_driven. Another"
                                                + " body, such as a JSON text, fails"),
           producerOut = @BodyType(value = Carrier.UNCHANGED,
                                   byOption = {
                                           @BodyType.When(option = "operation", value = "SEARCH", carriers = Carrier.LIST,
                                                          javaType = "java.util.List<javax.naming.directory.Attributes>"),
                                           @BodyType.When(option = "operation", value = "FUNCTION_DRIVEN",
                                                          carriers = Carrier.UNKNOWN) },
                                   description = "bind, unbind, authenticate and modify_attributes leave the Map as it was;"
                                                 + " a failed authenticate throws an exception. search gives a List of the"
                                                 + " Attributes of the entries found, function_driven what the function"
                                                 + " returns"))
public class SpringLdapEndpoint extends DefaultEndpoint {

    private static final String OBJECT_SCOPE_NAME = "object";
    private static final String ONELEVEL_SCOPE_NAME = "onelevel";
    private static final String SUBTREE_SCOPE_NAME = "subtree";

    private LdapTemplate ldapTemplate;
    @UriPath(description = "The name of the Spring LDAP LdapTemplate bean in the registry that performs the operations."
                           + " The context source of this template sets the LDAP URL, the credentials and, optionally,"
                           + " the base DN.")
    @Metadata(required = true)
    private String templateName;
    @UriParam(description = "The LDAP operation to perform with the Map in the message body: search (the body becomes the"
                            + " List of the Attributes of the entries that match filter, searched from dn with the scope"
                            + " option), bind (creates the entry dn with the Attributes in attributes), unbind (deletes"
                            + " the entry dn, which must have no children), authenticate (finds the single entry below"
                            + " dn that matches filter and binds as it with password; no entry, several entries or a"
                            + " wrong password fail), modify_attributes (applies the ModificationItem array in"
                            + " modificationItems to the entry dn) or function_driven (calls the BiFunction in function"
                            + " with the LdapTemplate and the value of request, and the body becomes its result).")
    @Metadata(required = true)
    private LdapOperation operation;
    @UriParam(defaultValue = "subtree", enums = "object,onelevel,subtree",
              description = "The search scope (SearchControls) of the search operation: object searches only the entry dn"
                            + " itself, onelevel the direct children of dn, and subtree dn and all the entries below it."
                            + " Only the search operation uses it; authenticate uses the default search scope of the"
                            + " LdapTemplate. The value is case-sensitive, and any other value searches the subtree.")
    private String scope = SUBTREE_SCOPE_NAME;

    /**
     * Initializes the SpringLdapEndpoint using the provided template
     *
     * @param endpointUri  the full URI used to create this endpoint
     * @param component    the component that created this endpoint
     * @param templateName name of the LDAP template
     * @param ldapTemplate LDAP template, see org.springframework.ldap.core.LdapTemplate
     */
    public SpringLdapEndpoint(String endpointUri, SpringLdapComponent component, String templateName,
                              LdapTemplate ldapTemplate) {
        super(endpointUri, component);
        this.templateName = templateName;
        this.ldapTemplate = ldapTemplate;
    }

    @Override
    public Producer createProducer() throws Exception {
        return new SpringLdapProducer(this);
    }

    @Override
    public Consumer createConsumer(Processor processor) throws Exception {
        throw new UnsupportedOperationException("spring-ldap endpoint supports producer enrpoint only.");
    }

    @Override
    public String createEndpointUri() {
        return "spring-ldap://" + templateName + "?operation=" + operation.name() + "&scope=" + getScope();
    }

    public LdapTemplate getLdapTemplate() {
        return ldapTemplate;
    }

    public String getTemplateName() {
        return templateName;
    }

    /**
     * The name of the Spring LDAP LdapTemplate bean in the registry that performs the operations. The context source of
     * this template sets the LDAP URL, the credentials and, optionally, the base DN.
     */
    public void setTemplateName(String templateName) {
        this.templateName = templateName;
    }

    public LdapOperation getOperation() {
        return operation;
    }

    /**
     * The LDAP operation to perform with the Map in the message body: search (the body becomes the List of the
     * Attributes of the entries that match filter, searched from dn with the scope option), bind (creates the entry dn
     * with the Attributes in attributes), unbind (deletes the entry dn, which must have no children), authenticate
     * (finds the single entry below dn that matches filter and binds as it with password; no entry, several entries or
     * a wrong password fail), modify_attributes (applies the ModificationItem array in modificationItems to the entry
     * dn) or function_driven (calls the BiFunction in function with the LdapTemplate and the value of request, and the
     * body becomes its result).
     */
    public void setOperation(LdapOperation operation) {
        this.operation = operation;
    }

    public String getScope() {
        return scope;
    }

    /**
     * The search scope (SearchControls) of the search operation: object searches only the entry dn itself, onelevel the
     * direct children of dn, and subtree dn and all the entries below it. Only the search operation uses it;
     * authenticate uses the default search scope of the LdapTemplate. The value is case-sensitive, and any other value
     * searches the subtree.
     */
    public void setScope(String scope) {
        this.scope = scope;
    }

    public int scopeValue() {
        if (scope.equals(OBJECT_SCOPE_NAME)) {
            return SearchControls.OBJECT_SCOPE;
        } else if (scope.equals(ONELEVEL_SCOPE_NAME)) {
            return SearchControls.ONELEVEL_SCOPE;
        } else {
            return SearchControls.SUBTREE_SCOPE;
        }
    }
}
