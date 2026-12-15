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
package org.apache.camel.component.ldap;

import java.util.Map;

import javax.naming.directory.SearchControls;

import org.apache.camel.Category;
import org.apache.camel.Consumer;
import org.apache.camel.Processor;
import org.apache.camel.Producer;
import org.apache.camel.RuntimeCamelException;
import org.apache.camel.spi.BodyType;
import org.apache.camel.spi.BodyType.Carrier;
import org.apache.camel.spi.BodyTypes;
import org.apache.camel.spi.Metadata;
import org.apache.camel.spi.UriEndpoint;
import org.apache.camel.spi.UriParam;
import org.apache.camel.spi.UriPath;
import org.apache.camel.support.DefaultEndpoint;

/**
 * Perform searches on LDAP servers.
 */
@UriEndpoint(firstVersion = "1.5.0", scheme = "ldap", title = "LDAP", syntax = "ldap:dirContextName", producerOnly = true,
             category = { Category.DATABASE, Category.SECURITY })
@BodyTypes(producerIn = @BodyType(value = { Carrier.TEXT, Carrier.BYTES, Carrier.STREAM, Carrier.FILE },
                                  description = "The LDAP search filter, such as (objectClass=person), as text, or bytes, a"
                                                + " stream or a file of it. A Map or a POJO is read as its toString(), which is"
                                                + " not a filter, and no body fails as an empty filter"),
           producerOut = @BodyType(value = Carrier.LIST, javaType = "java.util.List<javax.naming.directory.SearchResult>",
                                   description = "The entries found under the base DN: a List of SearchResult, empty when"
                                                 + " none match, all the pages of them with pageSize"))
public class LdapEndpoint extends DefaultEndpoint {
    public static final String SYSTEM_DN = "ou=system";
    public static final String OBJECT_SCOPE = "object";
    public static final String ONELEVEL_SCOPE = "onelevel";
    public static final String SUBTREE_SCOPE = "subtree";

    @UriPath(description = "Name of either a javax.naming.directory.DirContext, or java.util.Hashtable, or Map bean "
                           + "to lookup in the registry. If the bean is either a Hashtable or Map then a new "
                           + "javax.naming.directory.DirContext instance is created for each use. If the bean is a "
                           + "javax.naming.directory.DirContext then the bean is used as given, and it is closed "
                           + "after each use, so the bean must be prototype scoped (a new instance for each lookup). "
                           + "A singleton javax.naming.directory.InitialDirContext bean works for one exchange only, "
                           + "so in those situations use java.util.Hashtable or Map instead.")
    @Metadata(required = true)
    private String dirContextName;
    @UriParam(defaultValue = SYSTEM_DN,
              description = "The search base: the DN of the entry where the search starts, passed as the name to"
                            + " DirContext.search(). It is relative to the DN of the DirContext, so it is the full DN,"
                            + " such as ou=users,dc=example,dc=com, when the provider URL of the DirContext has no DN."
                            + " The default ou=system is the system partition of Apache Directory Server.")
    private String base = SYSTEM_DN;
    @UriParam(defaultValue = SUBTREE_SCOPE, enums = "object,onelevel,subtree",
              description = "The search scope, which sets how deep the search goes from the search base: object searches"
                            + " the base entry only, onelevel searches the entries directly below the base entry (not"
                            + " the base entry itself), and subtree searches the base entry and all the entries below it.")
    private String scope = SUBTREE_SCOPE;
    @UriParam(description = "The number of entries per page, to read the result in pages with the LDAP paged results"
                            + " control (PagedResultsControl, RFC 2696), for when the server limits the number of entries"
                            + " that one search returns (the size limit, such as 1000 entries in Active Directory). The"
                            + " producer reads all the pages and returns all the entries in one list. The control is sent"
                            + " as critical, so a server that does not support paging fails the search. Paging needs a"
                            + " DirContext bean that is an LdapContext, such as an InitialLdapContext; the DirContext that"
                            + " the component creates from a Hashtable or Map bean is not one, and the exchange fails with"
                            + " an IllegalArgumentException. When not set, the producer does one search without paging,"
                            + " which fails with a SizeLimitExceededException when the server size limit is reached.")
    private Integer pageSize;
    @UriParam(description = "Comma-separated list of the attribute names to return in each entry of the result, such as"
                            + " uid,cn (the returning attributes of the SearchControls). Do not put spaces around the"
                            + " commas, as each name is sent to the server as given, and the server ignores a name it"
                            + " does not know. When not set, the server returns all the user attributes of each entry.")
    private String returnedAttributes;

    protected LdapEndpoint(String endpointUri, String remaining, LdapComponent component) {
        super(endpointUri, component);
        this.dirContextName = remaining;
    }

    @Override
    public Consumer createConsumer(Processor processor) throws Exception {
        throw new RuntimeCamelException("An LDAP Consumer would be the LDAP server itself! No such support here");
    }

    @Override
    public Producer createProducer() throws Exception {
        return new LdapProducer(this, dirContextName, base, toSearchControlScope(scope), pageSize, returnedAttributes);
    }

    public String getDirContextName() {
        return dirContextName;
    }

    /**
     * Name of either a javax.naming.directory.DirContext, or java.util.Hashtable, or Map bean to lookup in the
     * registry. If the bean is either a Hashtable or Map then a new javax.naming.directory.DirContext instance is
     * created for each use. If the bean is a javax.naming.directory.DirContext then the bean is used as given, and it
     * is closed after each use, so the bean must be prototype scoped (a new instance for each lookup). A singleton
     * javax.naming.directory.InitialDirContext bean works for one exchange only, so in those situations use
     * java.util.Hashtable or Map instead.
     */
    public void setDirContextName(String dirContextName) {
        this.dirContextName = dirContextName;
    }

    /**
     * The number of entries per page, to read the result in pages with the LDAP paged results control
     * (PagedResultsControl, RFC 2696), for when the server limits the number of entries that one search returns (the
     * size limit, such as 1000 entries in Active Directory). The producer reads all the pages and returns all the
     * entries in one list. The control is sent as critical, so a server that does not support paging fails the search.
     * Paging needs a DirContext bean that is an LdapContext, such as an InitialLdapContext; the DirContext that the
     * component creates from a Hashtable or Map bean is not one, and the exchange fails with an
     * IllegalArgumentException. When not set, the producer does one search without paging, which fails with a
     * SizeLimitExceededException when the server size limit is reached.
     */
    public void setPageSize(Integer pageSize) {
        this.pageSize = pageSize;
    }

    public Integer getPageSize() {
        return pageSize;
    }

    public String getBase() {
        return base;
    }

    /**
     * The search base: the DN of the entry where the search starts, passed as the name to DirContext.search(). It is
     * relative to the DN of the DirContext, so it is the full DN, such as ou=users,dc=example,dc=com, when the provider
     * URL of the DirContext has no DN. The default ou=system is the system partition of Apache Directory Server.
     */
    public void setBase(String base) {
        this.base = base;
    }

    public String getScope() {
        return scope;
    }

    /**
     * The search scope, which sets how deep the search goes from the search base: object searches the base entry only,
     * onelevel searches the entries directly below the base entry (not the base entry itself), and subtree searches the
     * base entry and all the entries below it.
     */
    public void setScope(String scope) {
        this.scope = scope;
    }

    public String getReturnedAttributes() {
        return returnedAttributes;
    }

    /**
     * Comma-separated list of the attribute names to return in each entry of the result, such as uid,cn (the returning
     * attributes of the SearchControls). Do not put spaces around the commas, as each name is sent to the server as
     * given, and the server ignores a name it does not know. When not set, the server returns all the user attributes
     * of each entry.
     */
    public void setReturnedAttributes(String returnedAttributes) {
        this.returnedAttributes = returnedAttributes;
    }

    private int toSearchControlScope(String scope) {
        if (scope.equalsIgnoreCase(OBJECT_SCOPE)) {
            return SearchControls.OBJECT_SCOPE;
        } else if (scope.equalsIgnoreCase(ONELEVEL_SCOPE)) {
            return SearchControls.ONELEVEL_SCOPE;
        } else if (scope.equalsIgnoreCase(SUBTREE_SCOPE)) {
            return SearchControls.SUBTREE_SCOPE;
        } else {
            throw new IllegalArgumentException(
                    "Invalid search scope \"" + scope
                                               + "\" for LdapEndpoint: " + getEndpointUri());
        }
    }
}
