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

import java.util.HashMap;
import java.util.Map;

import javax.sql.DataSource;

import org.apache.camel.Category;
import org.apache.camel.Consumer;
import org.apache.camel.Processor;
import org.apache.camel.Producer;
import org.apache.camel.component.sql.SqlServiceLocationHelper;
import org.apache.camel.component.sql.stored.template.TemplateParser;
import org.apache.camel.spi.BeanIntrospection;
import org.apache.camel.spi.BodyType;
import org.apache.camel.spi.BodyType.Carrier;
import org.apache.camel.spi.BodyTypes;
import org.apache.camel.spi.EndpointServiceLocation;
import org.apache.camel.spi.Metadata;
import org.apache.camel.spi.UriEndpoint;
import org.apache.camel.spi.UriParam;
import org.apache.camel.spi.UriPath;
import org.apache.camel.support.DefaultEndpoint;
import org.apache.camel.support.PluginHelper;
import org.apache.camel.util.UnsafeUriCharactersEncoder;
import org.apache.camel.util.UnwrapHelper;
import org.springframework.jdbc.core.JdbcTemplate;

/**
 * Perform SQL queries as a JDBC Stored Procedures using Spring JDBC.
 */
@UriEndpoint(firstVersion = "2.17.0", scheme = "sql-stored", title = "SQL Stored Procedure", syntax = "sql-stored:template",
             producerOnly = true, category = { Category.DATABASE }, headersClass = SqlStoredConstants.class)
@BodyTypes(producerIn = @BodyType(value = Carrier.ANY,
                                  byOption = {
                                          @BodyType.When(option = "batch", value = "true",
                                                         carriers = { Carrier.LIST, Carrier.ITERATOR, Carrier.MAP }),
                                          @BodyType.When(option = "useMessageBodyForTemplate", value = "true",
                                                         carriers = Carrier.TEXT) },
                                  description = "What the expressions of the IN parameters read: a :#name parameter takes"
                                                + " its value from a Map body, or else from the header. With batch, a List or"
                                                + " an Iterator of such bodies, one batch item each (a single Map is one"
                                                + " batch item); with useMessageBodyForTemplate, the template as text, with the"
                                                + " parameters in the CamelSqlStoredParameters header"),
           producerOut = @BodyType(value = Carrier.MAP, javaType = "java.util.Map<String, Object>",
                                   dependsOn = "outputHeader",
                                   byOption = {
                                           @BodyType.When(option = "noop", value = "true", carriers = Carrier.UNCHANGED),
                                           @BodyType.When(option = "batch", value = "true", carriers = Carrier.UNCHANGED) },
                                   description = "A Map of the names of the OUT and INOUT parameters and their values, with"
                                                 + " a result set the procedure returns under #result-set-1 (a List of Maps)"
                                                 + " and the update count under #update-count-1, which is also in the"
                                                 + " CamelSqlStoredUpdateCount header. With outputHeader the Map is in that"
                                                 + " header and the body is unchanged; batch leaves the body unchanged, with"
                                                 + " the total of the known update counts in the header"))
public class SqlStoredEndpoint extends DefaultEndpoint implements EndpointServiceLocation {

    private CallableStatementWrapperFactory wrapperFactory;
    private JdbcTemplate jdbcTemplate;

    private boolean serviceLocationEnabled;
    private String serviceUrl;
    private Map<String, String> serviceMetadata;

    @UriPath(description = "The stored procedure to call: its name and its parameters in parentheses, for example"
                           + " STOREDSAMPLE(INTEGER ${header.num1}, INTEGER :#num2, INOUT INTEGER :#num3 result1, OUT INTEGER"
                           + " result2). An IN parameter is a SQL type (a java.sql.Types name or a number) and its value (a"
                           + " Simple expression, or :#name); an OUT parameter is a SQL type and the name of its value in the"
                           + " result; INOUT combines both. Prefix it with file: or classpath: to load the template from a"
                           + " resource.")
    @Metadata(required = true, supportFileReference = true, largeInput = true, inputLanguage = "sql",
              supportSimpleExpression = true)
    private String template;
    @UriParam(description = "The DataSource to use to connect to the database. It takes precedence over the DataSource of the"
                            + " component.")
    private DataSource dataSource;
    @UriParam(description = "Whether to call the stored procedure once for each item of the message body (or of the"
                            + " CamelSqlStoredParameters header with useMessageBodyForTemplate), as one JDBC batch. The body is"
                            + " a List or an Iterator of items, typically Maps with the values of the IN parameters; a single"
                            + " Map is one item. Only IN parameters are supported. The body is not changed, and the"
                            + " CamelSqlStoredUpdateCount header holds the sum of the update counts.")
    private boolean batch;
    @UriParam(label = "security", security = "insecure:dev", insecureValue = "true",
              description = "Whether the producer calls the template in the message body instead of the template of the"
                            + " endpoint; it is not loaded as a resource. The IN parameters then take their values from the"
                            + " CamelSqlStoredParameters header instead of the body. The ${...} values in the template are"
                            + " evaluated as Simple expressions, so enable it only when the message body is trusted, since it"
                            + " lets a message choose the stored procedure and its arguments.")
    private boolean useMessageBodyForTemplate;
    @UriParam(defaultValue = "false", label = "security", security = "insecure:dev", insecureValue = "true",
              description = "Whether to allow overriding the endpoint-configured stored-procedure template with the"
                            + " CamelSqlStoredTemplate header. Disabled by default; a header-supplied template is"
                            + " resolved with placeholders only, never as a file:, http:, https: or classpath:"
                            + " resource. The ${...} values in it are evaluated as Simple expressions.")
    private boolean allowTemplateFromHeader;
    @UriParam(description = "Whether the producer leaves the message body unchanged instead of setting the result (the Map of"
                            + " the OUT parameters) in it. The CamelSqlStoredUpdateCount header is still set. Takes precedence"
                            + " over outputHeader.")
    private boolean noop;
    @UriParam(description = "The name of a header to store the result (the Map of the OUT parameters) in instead of the"
                            + " message body, which is then not changed.")
    private String outputHeader;
    @UriParam(description = "Whether the stored procedure is a function: Spring JDBC calls it as {? = call name(...)}, and"
                            + " the first parameter of the template, declared as OUT, receives the return value.")
    private boolean function;
    @UriParam(label = "advanced", prefix = "template.", multiValue = true,
              description = "Properties of the Spring JdbcTemplate that calls the stored procedure, such as"
                            + " template.queryTimeout (in seconds) and template.maxRows.")
    private Map<String, Object> templateOptions;

    public SqlStoredEndpoint(String uri, SqlStoredComponent component) {
        super(uri, component);
    }

    public SqlStoredEndpoint(String uri, SqlStoredComponent component, JdbcTemplate jdbcTemplate) {
        super(uri, component);
        setJdbcTemplate(jdbcTemplate);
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

    @Override
    public Producer createProducer() throws Exception {
        return new SqlStoredProducer(this);
    }

    @Override
    public Consumer createConsumer(Processor processor) throws Exception {
        throw new UnsupportedOperationException("Consumer not supported");
    }

    @Override
    protected String createEndpointUri() {
        // Make sure it's properly encoded
        return "sql-stored:" + UnsafeUriCharactersEncoder.encode(this.template);
    }

    protected CallableStatementWrapperFactory getWrapperFactory() {
        return wrapperFactory;
    }

    @Override
    protected void doInit() throws Exception {
        super.doInit();
        this.wrapperFactory = new CallableStatementWrapperFactory(
                jdbcTemplate, new TemplateParser(getCamelContext().getClassResolver()), isFunction());
    }

    @Override
    protected void doStart() throws Exception {
        if (isServiceLocationEnabled()) {
            // we need to use reflection to find the URL to the database, so do this once on startup
            BeanIntrospection bi = PluginHelper.getBeanIntrospection(getCamelContext());
            DataSource ds = getDataSource();
            // unwrap if ds is from a synthetic ClientProxy bean
            if (ds != null && ds.getClass().getName().endsWith("ClientProxy")) {
                DataSource actual = UnwrapHelper.unwrapClientProxy(ds);
                if (actual != null) {
                    ds = actual;
                }
            }
            serviceUrl = SqlServiceLocationHelper.getJDBCURLFromDataSource(bi, ds);

            serviceMetadata = new HashMap<>();
            String user = SqlServiceLocationHelper.getUsernameFromConnectionFactory(bi, ds);
            if (user != null) {
                serviceMetadata.put("username", user);
            }
        }
    }

    @Override
    protected void doStop() throws Exception {
        super.doStop();
        if (this.wrapperFactory != null) {
            this.wrapperFactory.shutdown();
        }
    }

    @Override
    public String getServiceUrl() {
        return serviceUrl;
    }

    @Override
    public String getServiceProtocol() {
        return "jdbc";
    }

    @Override
    public Map<String, String> getServiceMetadata() {
        if (serviceMetadata != null && !serviceMetadata.isEmpty()) {
            return serviceMetadata;
        }
        return null;
    }

    public JdbcTemplate getJdbcTemplate() {
        return jdbcTemplate;
    }

    public void setJdbcTemplate(JdbcTemplate jdbcTemplate) {
        this.jdbcTemplate = jdbcTemplate;
    }

    public boolean isBatch() {
        return batch;
    }

    /**
     * Whether to call the stored procedure once for each item of the message body (or of the CamelSqlStoredParameters
     * header with useMessageBodyForTemplate), as one JDBC batch. The body is a List or an Iterator of items, typically
     * Maps with the values of the IN parameters; a single Map is one item. Only IN parameters are supported. The body
     * is not changed, and the CamelSqlStoredUpdateCount header holds the sum of the update counts.
     */
    public void setBatch(boolean batch) {
        this.batch = batch;
    }

    public boolean isUseMessageBodyForTemplate() {
        return useMessageBodyForTemplate;
    }

    /**
     * Whether the producer calls the template in the message body instead of the template of the endpoint; it is not
     * loaded as a resource. The IN parameters then take their values from the CamelSqlStoredParameters header instead
     * of the body. The ${...} values in the template are evaluated as Simple expressions, so enable it only when the
     * message body is trusted, since it lets a message choose the stored procedure and its arguments.
     */
    public void setUseMessageBodyForTemplate(boolean useMessageBodyForTemplate) {
        this.useMessageBodyForTemplate = useMessageBodyForTemplate;
    }

    public boolean isAllowTemplateFromHeader() {
        return allowTemplateFromHeader;
    }

    /**
     * Whether to allow overriding the endpoint-configured stored-procedure template with the CamelSqlStoredTemplate
     * header. Disabled by default; a header-supplied template is resolved with placeholders only, never as a file:,
     * http:, https: or classpath: resource. The ${...} values in it are evaluated as Simple expressions.
     */
    public void setAllowTemplateFromHeader(boolean allowTemplateFromHeader) {
        this.allowTemplateFromHeader = allowTemplateFromHeader;
    }

    public boolean isNoop() {
        return noop;
    }

    /**
     * Whether the producer leaves the message body unchanged instead of setting the result (the Map of the OUT
     * parameters) in it. The CamelSqlStoredUpdateCount header is still set. Takes precedence over outputHeader.
     */
    public void setNoop(boolean noop) {
        this.noop = noop;
    }

    public String getOutputHeader() {
        return outputHeader;
    }

    /**
     * The name of a header to store the result (the Map of the OUT parameters) in instead of the message body, which is
     * then not changed.
     */
    public void setOutputHeader(String outputHeader) {
        this.outputHeader = outputHeader;
    }

    public String getTemplate() {
        return template;
    }

    /**
     * The stored procedure to call: its name and its parameters in parentheses, for example STOREDSAMPLE(INTEGER
     * ${header.num1}, INTEGER :#num2, INOUT INTEGER :#num3 result1, OUT INTEGER result2). An IN parameter is a SQL type
     * (a java.sql.Types name or a number) and its value (a Simple expression, or :#name); an OUT parameter is a SQL
     * type and the name of its value in the result; INOUT combines both. Prefix it with file: or classpath: to load the
     * template from a resource.
     */
    public void setTemplate(String template) {
        this.template = template;
    }

    public DataSource getDataSource() {
        return dataSource;
    }

    /**
     * The DataSource to use to connect to the database. It takes precedence over the DataSource of the component.
     */
    public void setDataSource(DataSource dataSource) {
        this.dataSource = dataSource;
    }

    public boolean isFunction() {
        return function;
    }

    /**
     * Whether the stored procedure is a function: Spring JDBC calls it as {? = call name(...)}, and the first parameter
     * of the template, declared as OUT, receives the return value.
     */
    public void setFunction(boolean function) {
        this.function = function;
    }

    public Map<String, Object> getTemplateOptions() {
        return templateOptions;
    }

    /**
     * Properties of the Spring JdbcTemplate that calls the stored procedure, such as template.queryTimeout (in seconds)
     * and template.maxRows.
     */
    public void setTemplateOptions(Map<String, Object> templateOptions) {
        this.templateOptions = templateOptions;
    }
}
