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
package org.apache.camel.component.wordpress;

import java.net.URI;
import java.net.URISyntaxException;
import java.util.Map;

import org.apache.camel.component.wordpress.api.WordpressConstants;
import org.apache.camel.component.wordpress.api.model.SearchCriteria;
import org.apache.camel.spi.Metadata;
import org.apache.camel.spi.UriParam;
import org.apache.camel.spi.UriParams;
import org.apache.camel.util.StringHelper;

@UriParams
public class WordpressConfiguration {

    private URI uri;

    @UriParam(description = "The URL of the WordPress REST API of your site, for example http://myblog.com/wp-json/")
    @Metadata(required = true)
    private String url;
    @UriParam(description = "The version of the WordPress REST API, used in the request paths (wp/v2/posts for version 2).",
              defaultValue = WordpressConstants.API_VERSION)
    private String apiVersion = WordpressConstants.API_VERSION;
    @UriParam(description = "The name of an authorized user, needed to perform write operations.")
    private String user;
    @UriParam(description = "The password of the authorized user.", label = "security", security = "secret")
    private String password;
    @UriParam(description = "The id of the post or user to work with. With it, the consumer polls only this entity, and the producer"
                            + " updates it, or deletes it with the delete operation detail. Without it, the consumer polls the"
                            + " search criteria and the producer creates a new entity.")
    private Integer id;
    @UriParam(description = "The search parameters of the consumer, with the property names of PostSearchCriteria or"
                            + " UserSearchCriteria, for example criteria.perPage=10. Not used when searchCriteria or id is set.",
              prefix = "criteria.", multiValue = true)
    private Map<String, Object> criteria;
    @UriParam(description = "Whether the delete of a post removes it permanently instead of moving it to the trash. A user is always"
                            + " deleted permanently.")
    private boolean force;
    @UriParam(description = "The search criteria of the consumer: a PostSearchCriteria for post or a UserSearchCriteria for user, of the"
                            + " org.apache.camel.component.wordpress.api.model package. When set, the criteria options are not used.")
    private SearchCriteria searchCriteria;

    public String getUrl() {
        return url;
    }

    public URI getUri() {
        return uri;
    }

    /**
     * The URL of the WordPress REST API of your site, for example http://myblog.com/wp-json/
     */
    public void setUrl(String url) {
        this.url = url;
    }

    public String getApiVersion() {
        return apiVersion;
    }

    /**
     * The version of the WordPress REST API, used in the request paths (wp/v2/posts for version 2).
     */
    public void setApiVersion(String apiVersion) {
        this.apiVersion = apiVersion;
    }

    public String getPassword() {
        return password;
    }

    /**
     * The password of the authorized user.
     */
    public void setPassword(String password) {
        this.password = password;
    }

    public String getUser() {
        return user;
    }

    /**
     * The name of an authorized user, needed to perform write operations.
     */
    public void setUser(String user) {
        this.user = user;
    }

    public Integer getId() {
        return id;
    }

    /**
     * The id of the post or user to work with. With it, the consumer polls only this entity, and the producer updates
     * it, or deletes it with the delete operation detail. Without it, the consumer polls the search criteria and the
     * producer creates a new entity.
     */
    public void setId(Integer id) {
        this.id = id;
    }

    public Map<String, Object> getCriteria() {
        return criteria;
    }

    /**
     * The search parameters of the consumer, with the property names of PostSearchCriteria or UserSearchCriteria, for
     * example criteria.perPage=10. Not used when searchCriteria or id is set.
     */
    public void setCriteria(Map<String, Object> criteria) {
        this.criteria = criteria;
    }

    public boolean isForce() {
        return force;
    }

    /**
     * Whether the delete of a post removes it permanently instead of moving it to the trash. A user is always deleted
     * permanently.
     */
    public void setForce(boolean force) {
        this.force = force;
    }

    public SearchCriteria getSearchCriteria() {
        return searchCriteria;
    }

    /**
     * The search criteria of the consumer: a PostSearchCriteria for post or a UserSearchCriteria for user, of the
     * org.apache.camel.component.wordpress.api.model package. When set, the criteria options are not used.
     */
    public void setSearchCriteria(SearchCriteria searchCriteria) {
        this.searchCriteria = searchCriteria;
    }

    public void validate() {
        StringHelper.notEmpty(this.apiVersion, "apiVersion");
        StringHelper.notEmpty(this.url, "url");
        try {
            this.uri = new URI(url);
        } catch (URISyntaxException e) {
            throw new IllegalArgumentException("Impossible to set Wordpress API URL", e);
        }
    }

}
