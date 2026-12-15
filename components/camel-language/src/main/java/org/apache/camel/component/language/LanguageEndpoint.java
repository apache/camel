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
package org.apache.camel.component.language;

import java.io.IOException;
import java.io.InputStream;
import java.net.URLEncoder;
import java.nio.charset.StandardCharsets;

import org.apache.camel.Category;
import org.apache.camel.Component;
import org.apache.camel.Consumer;
import org.apache.camel.Expression;
import org.apache.camel.Processor;
import org.apache.camel.Producer;
import org.apache.camel.RuntimeCamelException;
import org.apache.camel.component.ResourceEndpoint;
import org.apache.camel.spi.BodyType;
import org.apache.camel.spi.BodyType.Carrier;
import org.apache.camel.spi.BodyTypes;
import org.apache.camel.spi.Language;
import org.apache.camel.spi.Metadata;
import org.apache.camel.spi.UriEndpoint;
import org.apache.camel.spi.UriParam;
import org.apache.camel.spi.UriPath;
import org.apache.camel.support.CamelContextHelper;
import org.apache.camel.support.EndpointHelper;
import org.apache.camel.support.ResourceHelper;
import org.apache.camel.util.IOHelper;

/**
 * Execute scripts in any of the languages supported by Camel.
 *
 * By having a component to execute language scripts, it allows more dynamic routing capabilities. For example by using
 * the Routing Slip or Dynamic Router EIPs you can send messages to language endpoints where the script is dynamic
 * defined as well.
 */
@UriEndpoint(firstVersion = "2.5.0", scheme = "language", title = "Language", syntax = "language:languageName:resourceUri",
             remote = false, producerOnly = true, category = { Category.CORE, Category.SCRIPT },
             headersClass = LanguageConstants.class)
@BodyTypes(producerIn = @BodyType(value = Carrier.ANY,
                                  description = "The body as the language of the script reads it. The script is in the uri,"
                                                + " the script option or a resource, or in the CamelLanguageScript header with"
                                                + " allowTemplateFromHeader=true, and never in the body"),
           producerOut = @BodyType(value = Carrier.UNKNOWN, dependsOn = { "transform", "binary" },
                                   javaTypeOption = "resultType",
                                   byOption = {
                                           @BodyType.When(option = "transform", value = "false", carriers = Carrier.UNCHANGED),
                                           @BodyType.When(option = "binary", value = "true", carriers = Carrier.STREAM) },
                                   description = "The result of the script, as the language gives it. Unchanged with"
                                                 + " transform=false. With binary=true the content of the resource as a"
                                                 + " stream, which is not evaluated"))
public class LanguageEndpoint extends ResourceEndpoint {

    private Language language;
    private Expression expression;
    private boolean contentResolvedFromResource;

    @UriPath(enums = "bean,constant,datasonnet,exchangeProperty,file,groovy,header,hl7terser,java,joor,jq,js,jsonpath"
                     + ",mvel,python,python3,quickjs,ref,simple,spel,tokenize,variable,xpath,xquery,xtokenize",
             description = "The name of the language that evaluates the script, such as simple, groovy, jsonpath or xpath."
                           + " The language is resolved by this name when the endpoint is created, so the JAR of the"
                           + " language (for example camel-groovy) must be on the classpath.")
    @Metadata(required = true)
    private String languageName;
    // resourceUri is optional in the language endpoint
    @UriPath(description = "The script, given in the URI after the language name, which is URL decoded as UTF-8."
                           + " With the resource: prefix it is instead the URI of a resource that holds the script, for"
                           + " example resource:classpath:script.txt or resource:file:script.txt (a resource without a"
                           + " scheme is loaded from the classpath). The content of such a resource is read once and"
                           + " kept in memory when contentCache is enabled, and the script option takes precedence over"
                           + " it. Without the prefix, a script that starts with classpath:, file:, http:, https:, ref:"
                           + " or bean: is loaded from that resource, and #name looks it up in the Registry, on every"
                           + " message unless cacheScript is enabled.")
    @Metadata(supportFileReference = true)
    private String resourceUri;
    @UriParam(description = "The script to evaluate, as an alternative to giving it in the URI after the language name."
                            + " It takes precedence over a resource given with the resource: prefix. A script that"
                            + " starts with classpath:, file:, http:, https:, ref: or bean: is loaded from that resource,"
                            + " and #name looks it up in the Registry, on every message unless cacheScript is enabled.")
    private String script;
    @UriParam(defaultValue = "true",
              description = "Whether the result of the script replaces the message body. When false, the script is still"
                            + " evaluated, but its result is discarded and the message body is unchanged.")
    private boolean transform = true;
    @UriParam(label = "advanced",
              description = "Whether the content of the resource is binary data instead of a script. When true, the"
                            + " content is not evaluated, and the result is the content as a java.io.InputStream. Applies"
                            + " only when the script is loaded from a resource (with the resource: prefix, a scheme such"
                            + " as classpath: or file:, or #name). An inline script, or a script in the"
                            + " CamelLanguageScript header, is evaluated as usual.")
    private boolean binary;
    @UriParam(label = "advanced",
              description = "Whether to compile the script once and reuse the compiled expression for every message,"
                            + " instead of compiling it for each message. An inline script, or a script loaded from"
                            + " classpath:, file:, http:, https:, ref: or bean: (which is then loaded only once), is"
                            + " compiled before the first message. A script from a resource with the resource: prefix is"
                            + " compiled at the first message, and is kept only while contentCache is enabled. Reusing the"
                            + " expression can carry state of the language from one exchange to the next. A script in"
                            + " the CamelLanguageScript header is never cached.")
    private boolean cacheScript;
    @UriParam(defaultValue = "false",
              description = "Whether the script can be given in the CamelLanguageScript message header. The header, when"
                            + " present, takes precedence over the script of the endpoint, is used for that message only,"
                            + " and is removed after use. It holds an org.apache.camel.Expression or the script text; text"
                            + " that starts with resource:, classpath:, file:, http:, https:, ref: or bean: is loaded from"
                            + " that resource, and #name looks it up in the Registry. Enable this only when the header"
                            + " cannot come from an untrusted sender, as the sender can then run any script of the"
                            + " language and load any resource.")
    private boolean allowTemplateFromHeader;
    @UriParam(description = "The fully qualified class name of the type of the result, such as java.lang.String. The"
                            + " language is given this type when it compiles the script, and the result is converted to it."
                            + " Binary content is not converted.")
    private String resultType;
    private volatile Class<?> resultTypeClass;

    public LanguageEndpoint(String endpointUri, Component component, Language language, Expression expression,
                            String resourceUri) {
        super(endpointUri, component, resourceUri);
        this.language = language;
        this.expression = expression;
    }

    @Override
    public boolean isRemote() {
        return false;
    }

    @Override
    protected void doInit() throws Exception {
        if (language == null && languageName != null) {
            language = getCamelContext().resolveLanguage(languageName);
        }
        if (resultTypeClass == null && resultType != null) {
            resultTypeClass = getCamelContext().getClassResolver().resolveMandatoryClass(resultType);
        }
        // binary content is not a script, so it is not pre-loaded as an expression
        if (cacheScript && !binary && expression == null && script != null) {
            boolean external = script.startsWith("file:") || script.startsWith("http:");
            if (!external) {
                // we can pre optimize this as the script can be loaded from classpath or registry etc
                script = resolveScript(script);
                expression = language.createExpression(script, new Object[] { resultTypeClass });
            }
        }
        if (expression != null) {
            expression.init(getCamelContext());
        }
    }

    @Override
    public Producer createProducer() throws Exception {
        if (cacheScript && !binary && expression == null && script != null) {
            script = resolveScript(script);
            expression = language.createExpression(script, new Object[] { resultTypeClass });
            expression.init(getCamelContext());
        }

        return new LanguageProducer(this);
    }

    @Override
    public Consumer createConsumer(Processor processor) throws Exception {
        throw new RuntimeCamelException("Cannot consume to a LanguageEndpoint: " + getEndpointUri());
    }

    /**
     * Resolves the script.
     *
     * @param  script      script or uri for a script to load
     * @return             the script
     * @throws IOException is thrown if error loading the script
     */
    protected String resolveScript(String script) throws IOException {
        String answer;

        if (ResourceHelper.hasScheme(script)) {
            InputStream is = loadResource(script);
            answer = getCamelContext().getTypeConverter().convertTo(String.class, is);
            IOHelper.close(is);
        } else if (EndpointHelper.isReferenceParameter(script)) {
            answer = CamelContextHelper.mandatoryLookup(getCamelContext(), script, String.class);
        } else {
            answer = script;
        }

        return answer;
    }

    @Override
    protected String createEndpointUri() {
        String s = script;
        s = URLEncoder.encode(s, StandardCharsets.UTF_8);
        return languageName + ":" + s;
    }

    public Language getLanguage() {
        return language;
    }

    public Expression getExpression() {
        if (isContentResolvedFromResource() && isContentCacheCleared()) {
            return null;
        }
        return expression;
    }

    public void setExpression(Expression expression) {
        this.expression = expression;
    }

    public boolean isTransform() {
        return transform;
    }

    /**
     * Whether the result of the script replaces the message body. When false, the script is still evaluated, but its
     * result is discarded and the message body is unchanged.
     */
    public void setTransform(boolean transform) {
        this.transform = transform;
    }

    public boolean isBinary() {
        return binary;
    }

    /**
     * Whether the content of the resource is binary data instead of a script. When true, the content is not evaluated,
     * and the result is the content as a java.io.InputStream. Applies only when the script is loaded from a resource
     * (with the resource: prefix, a scheme such as classpath: or file:, or #name). An inline script, or a script in the
     * CamelLanguageScript header, is evaluated as usual.
     */
    public void setBinary(boolean binary) {
        this.binary = binary;
    }

    /**
     * The name of the language that evaluates the script, such as simple, groovy, jsonpath or xpath. The language is
     * resolved by this name when the endpoint is created, so the JAR of the language (for example camel-groovy) must be
     * on the classpath.
     */
    public void setLanguageName(String languageName) {
        this.languageName = languageName;
    }

    /**
     * The script, given in the URI after the language name, which is URL decoded as UTF-8. With the resource: prefix it
     * is instead the URI of a resource that holds the script, for example resource:classpath:script.txt or
     * resource:file:script.txt (a resource without a scheme is loaded from the classpath). The content of such a
     * resource is read once and kept in memory when contentCache is enabled, and the script option takes precedence
     * over it. Without the prefix, a script that starts with classpath:, file:, http:, https:, ref: or bean: is loaded
     * from that resource, and #name looks it up in the Registry, on every message unless cacheScript is enabled.
     */
    @Override
    public void setResourceUri(String resourceUri) {
        super.setResourceUri(resourceUri);
    }

    @Override
    public String getResourceUri() {
        return super.getResourceUri();
    }

    /**
     * The script to evaluate, as an alternative to giving it in the URI after the language name. It takes precedence
     * over a resource given with the resource: prefix. A script that starts with classpath:, file:, http:, https:, ref:
     * or bean: is loaded from that resource, and #name looks it up in the Registry, on every message unless cacheScript
     * is enabled.
     */
    public void setScript(String script) {
        this.script = script;
    }

    public String getScript() {
        return script;
    }

    public boolean isContentResolvedFromResource() {
        return contentResolvedFromResource;
    }

    public void setContentResolvedFromResource(boolean contentResolvedFromResource) {
        this.contentResolvedFromResource = contentResolvedFromResource;
    }

    public boolean isCacheScript() {
        return cacheScript;
    }

    /**
     * Whether to compile the script once and reuse the compiled expression for every message, instead of compiling it
     * for each message. An inline script, or a script loaded from classpath:, file:, http:, https:, ref: or bean:
     * (which is then loaded only once), is compiled before the first message. A script from a resource with the
     * resource: prefix is compiled at the first message, and is kept only while contentCache is enabled. Reusing the
     * expression can carry state of the language from one exchange to the next. A script in the CamelLanguageScript
     * header is never cached.
     */
    public void setCacheScript(boolean cacheScript) {
        this.cacheScript = cacheScript;
    }

    public boolean isAllowTemplateFromHeader() {
        return allowTemplateFromHeader;
    }

    /**
     * Whether the script can be given in the CamelLanguageScript message header. The header, when present, takes
     * precedence over the script of the endpoint, is used for that message only, and is removed after use. It holds an
     * org.apache.camel.Expression or the script text; text that starts with resource:, classpath:, file:, http:,
     * https:, ref: or bean: is loaded from that resource, and #name looks it up in the Registry. Enable this only when
     * the header cannot come from an untrusted sender, as the sender can then run any script of the language and load
     * any resource.
     */
    public void setAllowTemplateFromHeader(boolean allowTemplateFromHeader) {
        this.allowTemplateFromHeader = allowTemplateFromHeader;
    }

    public String getResultType() {
        return resultType;
    }

    /**
     * The fully qualified class name of the type of the result, such as java.lang.String. The language is given this
     * type when it compiles the script, and the result is converted to it. Binary content is not converted.
     */
    public void setResultType(String resultType) {
        this.resultType = resultType;
    }

    @Override
    public void clearContentCache() {
        super.clearContentCache();
        // must also clear expression and script
        expression = null;
        script = null;
    }

}
