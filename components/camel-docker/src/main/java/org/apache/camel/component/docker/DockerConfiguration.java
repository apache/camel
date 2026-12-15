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
package org.apache.camel.component.docker;

import java.util.HashMap;
import java.util.Map;

import org.apache.camel.RuntimeCamelException;
import org.apache.camel.spi.Metadata;
import org.apache.camel.spi.UriParam;
import org.apache.camel.spi.UriParams;
import org.apache.camel.spi.UriPath;

@UriParams
public class DockerConfiguration implements Cloneable {

    @UriPath(enums = "events,stats,auth,info,ping,version,imagebuild,imagecreate,imageinspect,imagelist,imagepull,imagepush,"
                     + "imageremove,imagesearch,imagetag,containerattach,containercommit,containercopyfile,containercreate,containerdiff,"
                     + "inspectcontainer,containerkill,containerlist,containerlog,containerpause,containerrestart,containerremove,containerstart,"
                     + "containerstop,containertop,containerunpause,containerwait,execcreate,execstart,networkconnect,networkcreate,networkremove",
             description = "The operation to perform: events and stats for the consumer, the others for the producer.")
    @Metadata(required = true)
    private DockerOperation operation;
    @UriParam(defaultValue = "localhost",
              description = "Docker host. In socket mode (socket=true), the path of the unix socket of the Docker "
                            + "daemon, where the default localhost means /var/run/docker.sock. A host with a tcp:// "
                            + "or unix:// scheme (such as tcp://myhost:2376 or unix:///var/run/docker.sock) is used "
                            + "as is, and then the port and socket options are not used.")
    @Metadata(required = true)
    private String host = DockerConstants.DEFAULT_HOST;
    @UriParam(defaultValue = "2375",
              description = "The TCP port of the Docker daemon. Not used in socket mode, or when the host is a tcp:// or"
                            + " unix:// URL.")
    private Integer port = 2375;
    @UriParam(label = "security", security = "secret",
              description = "User name to authenticate with")
    private String username;
    @UriParam(label = "security", security = "secret",
              description = "Password to authenticate with")
    private String password;
    @UriParam(description = "Email address associated with the user")
    private String email;
    @UriParam(label = "advanced", defaultValue = "https://index.docker.io/v1/",
              description = "The server address of the Docker registry.")
    private String serverAddress = "https://index.docker.io/v1/";
    @UriParam(description = "The timeout in milliseconds to connect to the Docker daemon, and also to wait for data of a"
                            + " response with JerseyDockerCmdExecFactory and NettyDockerCmdExecFactory."
                            + " Not used with other cmdExecFactory implementations. When not set, the defaults of"
                            + " the transport apply."
                            + " Note: with NettyDockerCmdExecFactory, the read timeout also applies to long-running"
                            + " streaming commands such as the events stream, waitcontainer, log follow, attach and stats;"
                            + " these will fail when no data arrives within the timeout. Leave requestTimeout unset for"
                            + " streaming endpoints.")
    private Integer requestTimeout;
    @UriParam(label = "security",
              description = "Whether to connect to the Docker daemon with TLS (HTTPS), using the certificates in certPath,"
                            + " which is then required. Creating the client fails when certPath is not a directory with the"
                            + " files ca.pem, cert.pem and key.pem.")
    private boolean secure;
    @UriParam(label = "security",
              description = "The directory with the CA certificate, and the certificate and the key of the client (ca.pem,"
                            + " cert.pem and key.pem), used when secure or tlsVerify is enabled.")
    private String certPath;
    @UriParam(label = "advanced", defaultValue = "100",
              description = "The maximum number of connections across all routes when using JerseyDockerCmdExecFactory."
                            + " Not used with NettyDockerCmdExecFactory or other factories.")
    private Integer maxTotalConnections = 100;
    @UriParam(label = "advanced", defaultValue = "100",
              description = "The maximum number of connections per route when using JerseyDockerCmdExecFactory."
                            + " Not used with NettyDockerCmdExecFactory or other factories.")
    private Integer maxPerRouteConnections = 100;
    @UriParam(label = "advanced",
              description = "Whether to use logging filter.")
    @Metadata(deprecationNote = "Not used: nothing reads this option when the Docker client is built")
    @Deprecated
    private boolean loggingFilter;
    @UriParam(label = "advanced",
              description = "Whether to follow redirect filter.")
    @Metadata(deprecationNote = "Not used: nothing reads this option when the Docker client is built")
    @Deprecated
    private boolean followRedirectFilter;
    @UriParam(label = "security", defaultValue = "false",
              description = "Whether to connect to the Docker daemon with TLS (HTTPS), as the DOCKER_TLS_VERIFY environment"
                            + " variable does for the Docker CLI. The same as secure: the certificates in certPath are"
                            + " then required, and the daemon is verified with the CA certificate in ca.pem.")
    private boolean tlsVerify;
    @UriParam(label = "producer,security", defaultValue = "false", security = "insecure:dev", insecureValue = "true",
              description = "Whether to allow overriding the connection and credential settings of the endpoint "
                            + "with the CamelDockerHost, CamelDockerPort, CamelDockerSocketEnabled, "
                            + "CamelDockerSecure, CamelDockerTlsVerify, CamelDockerCertPath, "
                            + "CamelDockerCmdExecFactory, CamelDockerUsername, CamelDockerPassword, CamelDockerEmail, "
                            + "CamelDockerServerAddress, CamelDockerRequestTimeout, CamelDockerMaxTotalConnections "
                            + "and CamelDockerMaxPerRouteConnections headers. Disabled by default; enable it only "
                            + "when the header source is trusted, since it lets a message choose the Docker daemon "
                            + "that the client connects to and how, and the registry that receives the username and "
                            + "password of the endpoint.")
    private boolean allowConnectionAndCredentialsFromHeaders;
    @UriParam(label = "advanced", defaultValue = "false",
              description = "Socket connection mode. When enabled, connects to the unix socket of the Docker "
                            + "daemon, whose path is given by the host option (the default localhost means "
                            + "/var/run/docker.sock), and the port is not used. When disabled, connects over TCP to "
                            + "the host and port.")
    private boolean socket;
    @UriParam(label = "advanced", defaultValue = "com.github.dockerjava.netty.NettyDockerCmdExecFactory",
              description = "The fully qualified class name of the DockerCmdExecFactory implementation of docker-java that"
                            + " sends the requests to the Docker daemon, such as"
                            + " com.github.dockerjava.netty.NettyDockerCmdExecFactory (the default) or"
                            + " com.github.dockerjava.jaxrs.JerseyDockerCmdExecFactory.")
    private String cmdExecFactory = DockerConstants.DEFAULT_CMD_EXEC_FACTORY;
    @UriParam(label = "advanced",
              description = "The parameters of the endpoint URI that are not options, such as containerId=myContainer."
                            + " The component sets them. Each one is the fallback for the CamelDocker header of the same"
                            + " name, such as containerId for CamelDockerContainerId.")
    private Map<String, Object> parameters = new HashMap<>();

    public String getHost() {
        return host;
    }

    /**
     * Docker host. In socket mode (socket=true), the path of the unix socket of the Docker daemon, where the default
     * localhost means /var/run/docker.sock. A host with a tcp:// or unix:// scheme (such as tcp://myhost:2376 or
     * unix:///var/run/docker.sock) is used as is, and then the port and socket options are not used.
     */
    public void setHost(String host) {
        this.host = host;
    }

    public Integer getPort() {
        return port;
    }

    /**
     * The TCP port of the Docker daemon. Not used in socket mode, or when the host is a tcp:// or unix:// URL.
     */
    public void setPort(Integer port) {
        this.port = port;
    }

    public String getUsername() {
        return username;
    }

    /**
     * User name to authenticate with
     */
    public void setUsername(String username) {
        this.username = username;
    }

    public String getPassword() {
        return password;
    }

    /**
     * Password to authenticate with
     */
    public void setPassword(String password) {
        this.password = password;
    }

    public String getEmail() {
        return email;
    }

    /**
     * Email address associated with the user
     */
    public void setEmail(String email) {
        this.email = email;
    }

    public String getServerAddress() {
        return serverAddress;
    }

    /**
     * The server address of the Docker registry.
     */
    public void setServerAddress(String serverAddress) {
        this.serverAddress = serverAddress;
    }

    public Integer getRequestTimeout() {
        return requestTimeout;
    }

    /**
     * The timeout in milliseconds to connect to the Docker daemon, and also to wait for data of a response with
     * JerseyDockerCmdExecFactory and NettyDockerCmdExecFactory. Not used with other cmdExecFactory implementations.
     * When not set, the defaults of the transport apply. Note: with NettyDockerCmdExecFactory, the read timeout also
     * applies to long-running streaming commands such as the events stream, waitcontainer, log follow, attach and
     * stats; these will fail when no data arrives within the timeout. Leave requestTimeout unset for streaming
     * endpoints.
     */
    public void setRequestTimeout(Integer requestTimeout) {
        this.requestTimeout = requestTimeout;
    }

    public boolean isSecure() {
        return secure;
    }

    /**
     * Whether to connect to the Docker daemon with TLS (HTTPS), using the certificates in certPath, which is then
     * required. Creating the client fails when certPath is not a directory with the files ca.pem, cert.pem and key.pem.
     */
    public void setSecure(boolean secure) {
        this.secure = secure;
    }

    public String getCertPath() {
        return certPath;
    }

    /**
     * The directory with the CA certificate, and the certificate and the key of the client (ca.pem, cert.pem and
     * key.pem), used when secure or tlsVerify is enabled.
     */
    public void setCertPath(String certPath) {
        this.certPath = certPath;
    }

    public Integer getMaxTotalConnections() {
        return maxTotalConnections;
    }

    /**
     * The maximum number of connections across all routes when using JerseyDockerCmdExecFactory. Not used with
     * NettyDockerCmdExecFactory or other factories.
     */
    public void setMaxTotalConnections(Integer maxTotalConnections) {
        this.maxTotalConnections = maxTotalConnections;
    }

    public Integer getMaxPerRouteConnections() {
        return maxPerRouteConnections;
    }

    /**
     * The maximum number of connections per route when using JerseyDockerCmdExecFactory. Not used with
     * NettyDockerCmdExecFactory or other factories.
     */
    public void setMaxPerRouteConnections(Integer maxPerRouteConnections) {
        this.maxPerRouteConnections = maxPerRouteConnections;
    }

    /**
     * Whether to use logging filter
     *
     * @deprecated Not used: nothing reads this option when the Docker client is built
     */
    @Deprecated
    public boolean isLoggingFilter() {
        return loggingFilter;
    }

    /**
     * Whether to use logging filter.
     *
     * @deprecated Not used: nothing reads this option when the Docker client is built
     */
    @Deprecated
    public void setLoggingFilter(boolean loggingFilterEnabled) {
        this.loggingFilter = loggingFilterEnabled;
    }

    /**
     * Whether to follow redirect filter
     *
     * @deprecated Not used: nothing reads this option when the Docker client is built
     */
    @Deprecated
    public boolean isFollowRedirectFilter() {
        return followRedirectFilter;
    }

    /**
     * Whether to follow redirect filter.
     *
     * @deprecated Not used: nothing reads this option when the Docker client is built
     */
    @Deprecated
    public void setFollowRedirectFilter(boolean followRedirectFilterEnabled) {
        this.followRedirectFilter = followRedirectFilterEnabled;
    }

    public Map<String, Object> getParameters() {
        return parameters;
    }

    /**
     * The parameters of the endpoint URI that are not options, such as containerId=myContainer. The component sets
     * them. Each one is the fallback for the CamelDocker header of the same name, such as containerId for
     * CamelDockerContainerId.
     */
    public void setParameters(Map<String, Object> parameters) {
        this.parameters = parameters;
    }

    public DockerOperation getOperation() {
        return operation;
    }

    /**
     * The operation to perform: events and stats for the consumer, the others for the producer.
     */
    public void setOperation(DockerOperation operation) {
        this.operation = operation;
    }

    public boolean isTlsVerify() {
        return tlsVerify;
    }

    /**
     * Whether to connect to the Docker daemon with TLS (HTTPS), as the DOCKER_TLS_VERIFY environment variable does for
     * the Docker CLI. The same as secure: the certificates in certPath are then required, and the daemon is verified
     * with the CA certificate in ca.pem.
     */
    public void setTlsVerify(boolean tlsVerify) {
        this.tlsVerify = tlsVerify;
    }

    public boolean isAllowConnectionAndCredentialsFromHeaders() {
        return allowConnectionAndCredentialsFromHeaders;
    }

    /**
     * Whether to allow overriding the connection and credential settings of the endpoint with the CamelDockerHost,
     * CamelDockerPort, CamelDockerSocketEnabled, CamelDockerSecure, CamelDockerTlsVerify, CamelDockerCertPath,
     * CamelDockerCmdExecFactory, CamelDockerUsername, CamelDockerPassword, CamelDockerEmail, CamelDockerServerAddress,
     * CamelDockerRequestTimeout, CamelDockerMaxTotalConnections and CamelDockerMaxPerRouteConnections headers. Disabled
     * by default; enable it only when the header source is trusted, since it lets a message choose the Docker daemon
     * that the client connects to and how, and the registry that receives the username and password of the endpoint.
     */
    public void setAllowConnectionAndCredentialsFromHeaders(boolean allowConnectionAndCredentialsFromHeaders) {
        this.allowConnectionAndCredentialsFromHeaders = allowConnectionAndCredentialsFromHeaders;
    }

    public boolean isSocket() {
        return socket;
    }

    /**
     * Socket connection mode. When enabled, connects to the unix socket of the Docker daemon, whose path is given by
     * the host option (the default localhost means /var/run/docker.sock), and the port is not used. When disabled,
     * connects over TCP to the host and port.
     */
    public void setSocket(boolean socket) {
        this.socket = socket;
    }

    public String getCmdExecFactory() {
        return cmdExecFactory;
    }

    /**
     * The fully qualified class name of the DockerCmdExecFactory implementation of docker-java that sends the requests
     * to the Docker daemon, such as com.github.dockerjava.netty.NettyDockerCmdExecFactory (the default) or
     * com.github.dockerjava.jaxrs.JerseyDockerCmdExecFactory.
     */
    public void setCmdExecFactory(String cmdExecFactory) {
        this.cmdExecFactory = cmdExecFactory;
    }

    public DockerConfiguration copy() {
        try {
            return (DockerConfiguration) clone();
        } catch (CloneNotSupportedException e) {
            throw new RuntimeCamelException(e);
        }
    }
}
