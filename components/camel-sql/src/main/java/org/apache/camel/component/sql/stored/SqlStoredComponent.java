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
package org.apache.camel.component.sql.stored;

import java.util.Map;

import javax.sql.DataSource;

import org.apache.camel.Endpoint;
import org.apache.camel.spi.Metadata;
import org.apache.camel.spi.SecretRotationAware;
import org.apache.camel.spi.annotations.Component;
import org.apache.camel.support.DataSourceHelper;
import org.apache.camel.support.DefaultComponent;
import org.apache.camel.support.PropertyBindingSupport;
import org.apache.camel.util.PropertiesHelper;
import org.springframework.jdbc.core.JdbcTemplate;

@Component("sql-stored")
public class SqlStoredComponent extends DefaultComponent implements SecretRotationAware {

    @Metadata(autowired = true,
              description = "The DataSource to use to connect to the database, for the endpoints that do not set their own."
                            + " A DataSource must be set on the component or on the endpoint.")
    private DataSource dataSource;
    @Metadata(label = "advanced",
              description = "Whether to detect the network address location of the database on startup."
                            + " This information is gathered via reflection on the DataSource, and is vendor specific."
                            + " This option can be used to turn this off.",
              defaultValue = "true")
    private boolean serviceLocationEnabled = true;
    @Metadata(label = "producer,security", defaultValue = "false", security = "insecure:dev", insecureValue = "true",
              description = "Whether to allow overriding the endpoint-configured stored-procedure template with the"
                            + " CamelSqlStoredTemplate header. Disabled by default; a header-supplied template is"
                            + " resolved with placeholders only, never as a file:/http: resource. This is the default for"
                            + " all sql-stored endpoints and can be overridden per endpoint.")
    private boolean allowTemplateFromHeader;

    @Override
    protected Endpoint createEndpoint(String uri, String template, Map<String, Object> parameters) throws Exception {
        SqlStoredEndpoint endpoint = new SqlStoredEndpoint(uri, this);
        endpoint.setServiceLocationEnabled(serviceLocationEnabled);
        endpoint.setAllowTemplateFromHeader(isAllowTemplateFromHeader());
        endpoint.setTemplate(template);
        setProperties(endpoint, parameters);

        // endpoint configured data source takes precedence
        DataSource ds = dataSource;
        if (endpoint.getDataSource() != null) {
            ds = endpoint.getDataSource();
        }
        if (ds == null) {
            throw new IllegalArgumentException("DataSource must be configured");
        }

        // create template
        JdbcTemplate jdbcTemplate = new JdbcTemplate(ds);
        Map<String, Object> templateOptions = PropertiesHelper.extractProperties(parameters, "template.");
        PropertyBindingSupport.bindProperties(getCamelContext(), jdbcTemplate, templateOptions);

        // set template on endpoint
        endpoint.setJdbcTemplate(jdbcTemplate);
        endpoint.setDataSource(ds);
        endpoint.setTemplateOptions(templateOptions);

        return endpoint;
    }

    public DataSource getDataSource() {
        return dataSource;
    }

    /**
     * The DataSource to use to connect to the database, for the endpoints that do not set their own. A DataSource must
     * be set on the component or on the endpoint.
     */
    public void setDataSource(DataSource dataSource) {
        this.dataSource = dataSource;
    }

    public boolean isServiceLocationEnabled() {
        return serviceLocationEnabled;
    }

    /**
     * Whether to detect the network address location of the database on startup. This information is gathered via
     * reflection on the DataSource, and is vendor specific. This option can be used to turn this off.
     */
    public void setServiceLocationEnabled(boolean serviceLocationEnabled) {
        this.serviceLocationEnabled = serviceLocationEnabled;
    }

    public boolean isAllowTemplateFromHeader() {
        return allowTemplateFromHeader;
    }

    /**
     * Whether to allow overriding the endpoint-configured stored-procedure template with the CamelSqlStoredTemplate
     * header. Disabled by default; a header-supplied template is resolved with placeholders only, never as a
     * file:/http: resource. This is the default for all sql-stored endpoints and can be overridden per endpoint.
     */
    public void setAllowTemplateFromHeader(boolean allowTemplateFromHeader) {
        this.allowTemplateFromHeader = allowTemplateFromHeader;
    }

    @Override
    public void onSecretRotation(Object source) throws Exception {
        DataSourceHelper.evictComponentDataSources(
                this.dataSource,
                getCamelContext().getEndpoints(),
                this,
                ep -> ep instanceof SqlStoredEndpoint ? ((SqlStoredEndpoint) ep).getDataSource() : null,
                source);
    }

}
