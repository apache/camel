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

import org.apache.camel.spi.Metadata;

/**
 * Docker Component constants
 */
public final class DockerConstants {

    public static final String DOCKER_PREFIX = "CamelDocker";

    public static final Map<String, Class<?>> DOCKER_DEFAULT_PARAMETERS = new HashMap<>();

    /**
     * Endpoint configuration defaults
     */
    public static final String DEFAULT_CMD_EXEC_FACTORY = "com.github.dockerjava.netty.NettyDockerCmdExecFactory";
    public static final String DEFAULT_HOST = "localhost";
    public static final String DEFAULT_SOCKET_PATH = "/var/run/docker.sock";

    /**
     * Connectivity *
     */
    public static final String DOCKER_CLIENT_PROFILE = "CamelDockerClientProfile";

    /**
     * Connectivity *
     */
    @Metadata(description = "The timeout in milliseconds to connect to the Docker daemon and to wait for data of a response,"
                            + " as the requestTimeout option. With NettyDockerCmdExecFactory (the default), this also applies"
                            + " as a read timeout to long-running streaming commands such as the events stream, waitcontainer,"
                            + " log follow, attach and stats. This header is ignored unless the endpoint enables"
                            + " allowConnectionAndCredentialsFromHeaders=true (disabled by default).",
              javaType = "Integer")
    public static final String DOCKER_API_REQUEST_TIMEOUT = "CamelDockerRequestTimeout";
    @Metadata(description = "The directory with the certificates and the key of the client, used when secure or tlsVerify is enabled."
                            + " This header is ignored unless the endpoint"
                            + " enables allowConnectionAndCredentialsFromHeaders=true (disabled by default).",
              javaType = "String")
    public static final String DOCKER_CERT_PATH = "CamelDockerCertPath";
    @Metadata(description = "The docker host. This header is ignored unless the endpoint"
                            + " enables allowConnectionAndCredentialsFromHeaders=true (disabled by default).",
              javaType = "String")
    public static final String DOCKER_HOST = "CamelDockerHost";
    @Metadata(description = "The docker port. This header is ignored unless the endpoint"
                            + " enables allowConnectionAndCredentialsFromHeaders=true (disabled by default).",
              javaType = "Integer")
    public static final String DOCKER_PORT = "CamelDockerPort";
    @Metadata(description = "The maximum number of connections per route when using JerseyDockerCmdExecFactory,"
                            + " as the maxPerRouteConnections option. This header is ignored unless the endpoint"
                            + " enables allowConnectionAndCredentialsFromHeaders=true (disabled by default).",
              javaType = "Integer")
    public static final String DOCKER_MAX_PER_ROUTE_CONNECTIONS = "CamelDockerMaxPerRouteConnections";
    @Metadata(description = "The maximum number of connections across all routes when using JerseyDockerCmdExecFactory,"
                            + " as the maxTotalConnections option. This header is ignored unless the endpoint"
                            + " enables allowConnectionAndCredentialsFromHeaders=true (disabled by default).",
              javaType = "Integer")
    public static final String DOCKER_MAX_TOTAL_CONNECTIONS = "CamelDockerMaxTotalConnections";
    @Metadata(description = "Whether to connect to the Docker daemon with HTTPS. This header is ignored unless the endpoint"
                            + " enables allowConnectionAndCredentialsFromHeaders=true (disabled by default).",
              javaType = "Boolean", defaultValue = "false")
    public static final String DOCKER_SECURE = "CamelDockerSecure";
    /**
     * @deprecated nothing reads this header; it pairs with the followRedirectFilter option, which has no effect
     */
    @Deprecated
    public static final String DOCKER_FOLLOW_REDIRECT_FILTER = "CamelDockerFollowRedirectFilter";
    /**
     * @deprecated nothing reads this header; it pairs with the loggingFilter option, which has no effect
     */
    @Deprecated
    public static final String DOCKER_LOGGING_FILTER = "CamelDockerLoggingFilter";
    @Metadata(description = "Whether to connect with TLS, the same as the secure option. This header is ignored unless the endpoint"
                            + " enables allowConnectionAndCredentialsFromHeaders=true (disabled by default).",
              javaType = "Boolean", defaultValue = "false")
    public static final String DOCKER_TLSVERIFY = "CamelDockerTlsVerify";
    @Metadata(description = "Socket connection mode: connect to the unix socket of the Docker daemon, whose path is given"
                            + " by the host (the default localhost means /var/run/docker.sock). This header is ignored"
                            + " unless the endpoint enables allowConnectionAndCredentialsFromHeaders=true (disabled by"
                            + " default).",
              javaType = "Boolean", defaultValue = "false")
    public static final String DOCKER_SOCKET_ENABLED = "CamelDockerSocketEnabled";
    @Metadata(description = "The fully qualified class name of the DockerCmdExecFactory implementation to use. This"
                            + " header is ignored unless the endpoint enables allowConnectionAndCredentialsFromHeaders=true"
                            + " (disabled by default).",
              javaType = "String")
    public static final String DOCKER_CMD_EXEC_FACTORY = "CamelDockerCmdExecFactory";

    /**
     * List Images *
     */
    @Metadata(description = "For imagelist: only list the images with this label, in the form key or key=value",
              javaType = "String")
    public static final String DOCKER_FILTER = "CamelDockerFilter";
    @Metadata(description = "For imagelist: also list the intermediate images. For containerlist: list all containers, not"
                            + " only the running ones",
              javaType = "Boolean")
    public static final String DOCKER_SHOW_ALL = "CamelDockerShowAll";

    /**
     * Common *
     */
    @Metadata(description = "The id or name of the container of the container operations, execcreate and networkconnect."
                            + " The stats consumer reads it from the containerId parameter of the endpoint URI",
              javaType = "String")
    public static final String DOCKER_CONTAINER_ID = "CamelDockerContainerId";
    @Metadata(description = "The id or name of the image for imageinspect, imageremove and imagetag", javaType = "String")
    public static final String DOCKER_IMAGE_ID = "CamelDockerImageId";

    /**
     * Auth *
     */
    @Metadata(description = "The email address associated with the user. This header is ignored unless the endpoint"
                            + " enables allowConnectionAndCredentialsFromHeaders=true (disabled by default).",
              javaType = "String")
    public static final String DOCKER_EMAIL = "CamelDockerEmail";
    @Metadata(description = "The password to authenticate with. This header is ignored unless the endpoint"
                            + " enables allowConnectionAndCredentialsFromHeaders=true (disabled by default).",
              javaType = "String")
    public static final String DOCKER_PASSWORD = "CamelDockerPassword";
    @Metadata(description = "The server address of the Docker registry. This header is ignored unless the endpoint"
                            + " enables allowConnectionAndCredentialsFromHeaders=true (disabled by default).",
              javaType = "String")
    public static final String DOCKER_SERVER_ADDRESS = "CamelDockerServerAddress";
    @Metadata(description = "The user name to authenticate with. This header is ignored unless the endpoint"
                            + " enables allowConnectionAndCredentialsFromHeaders=true (disabled by default).",
              javaType = "String")
    public static final String DOCKER_USERNAME = "CamelDockerUsername";

    /**
     * Pull *
     */
    @Metadata(description = "The registry", javaType = "String")
    public static final String DOCKER_REGISTRY = "CamelDockerRegistry";
    @Metadata(description = "The repository (image name) for imagecreate, imagepull, imagetag and containercommit",
              javaType = "String")
    public static final String DOCKER_REPOSITORY = "CamelDockerRepository";
    @Metadata(description = "The tag for imagepull, imagepush, imagetag and containercommit. For imagebuild, the name and"
                            + " optional tag of the built image, in the form name:tag",
              javaType = "String")
    public static final String DOCKER_TAG = "CamelDockerTag";

    /**
     * Push *
     */
    @Metadata(description = "The image name for imagepush. For containercreate, the name of the container", javaType = "String")
    public static final String DOCKER_NAME = "CamelDockerName";

    /**
     * Search *
     */
    @Metadata(description = "The term to search for with imagesearch", javaType = "String")
    public static final String DOCKER_TERM = "CamelDockerTerm";

    /**
     * Remove *
     */
    @Metadata(description = "For imageremove and imagetag: whether to force the operation. For containerremove: whether to"
                            + " kill and remove a running container",
              javaType = "Boolean")
    public static final String DOCKER_FORCE = "CamelDockerForce";
    @Metadata(description = "For imageremove: whether to keep the untagged parent images", javaType = "Boolean")
    public static final String DOCKER_NO_PRUNE = "CamelDockerNoPrune";

    /**
     * Events *
     */
    @Metadata(description = "The time in milliseconds before the start of the events consumer from which it also receives"
                            + " the past events",
              javaType = "Long")
    public static final String DOCKER_INITIAL_RANGE = "CamelDockerInitialRange";

    /**
     * List Container *
     */
    @Metadata(description = "For containerlist: only list the containers created before the container with this id or name,"
                            + " including the ones that are not running",
              javaType = "String")
    public static final String DOCKER_BEFORE = "CamelDockerBefore";
    @Metadata(description = "For containerlist: only list this number of the last created containers, including the ones"
                            + " that are not running",
              javaType = "Integer")
    public static final String DOCKER_LIMIT = "CamelDockerLimit";
    @Metadata(description = "For containerlist: whether to include the sizes of the containers", javaType = "Boolean")
    public static final String DOCKER_SHOW_SIZE = "CamelDockerShowSize";
    @Metadata(description = "For containerlist: only list the containers created after the container with this id or name,"
                            + " including the ones that are not running",
              javaType = "String")
    public static final String DOCKER_SINCE = "CamelDockerSince";

    /**
     * Remove Container *
     */
    @Metadata(description = "For containerremove: whether to also remove the anonymous volumes of the container",
              javaType = "Boolean")
    public static final String DOCKER_REMOVE_VOLUMES = "CamelDockerRemoveVolumes";

    /**
     * Attach Container *
     */
    @Metadata(description = "For containerattach and containerlog: whether to keep the stream open, so the operation waits"
                            + " until the container stops",
              javaType = "Boolean")
    public static final String DOCKER_FOLLOW_STREAM = "CamelDockerFollowStream";
    @Metadata(description = "For containerattach: whether to also return the output that the container wrote before the"
                            + " attach",
              javaType = "Boolean")
    public static final String DOCKER_LOGS = "CamelDockerLogs";
    @Metadata(description = "For containerattach and containerlog: whether to include the output of stderr",
              javaType = "Boolean")
    public static final String DOCKER_STD_ERR = "CamelDockerStdErr";
    @Metadata(description = "For containerattach and containerlog: whether to include the output of stdout",
              javaType = "Boolean")
    public static final String DOCKER_STD_OUT = "CamelDockerStdOut";
    @Metadata(description = "For containerlog: whether to start each line with its timestamp. Not used by containerattach",
              javaType = "Boolean")
    public static final String DOCKER_TIMESTAMPS = "CamelDockerTimestamps";

    /**
     * Logs *
     */
    @Metadata(description = "For containerlog: the number of lines to return from the end of the log", javaType = "Integer")
    public static final String DOCKER_TAIL = "CamelDockerTail";
    @Metadata(description = "For containerlog: whether to return all the lines of the log, in place of CamelDockerTail",
              javaType = "Boolean")
    public static final String DOCKER_TAIL_ALL = "CamelDockerTailAll";

    /**
     * Copy *
     */
    @Metadata(description = "Not used: docker-java does not send the host path of containercopyfile", javaType = "String")
    public static final String DOCKER_HOST_PATH = "CamelDockerHostPath";
    @Metadata(description = "For containercopyfile: the path of the file or directory in the container, which the operation"
                            + " returns as a tar archive",
              javaType = "String")
    public static final String DOCKER_RESOURCE = "CamelDockerResource";

    /**
     * Diff Container *
     */
    @Metadata(description = "For containerdiff: the id or name of the container, in place of CamelDockerContainerId, which is"
                            + " still required",
              javaType = "String")
    public static final String DOCKER_CONTAINER_ID_DIFF = "CamelDockerContainerIdDiff";

    /**
     * Stop Container *
     */
    @Metadata(description = "For containerstop and containerrestart: the number of seconds to wait for the container to stop"
                            + " before it is killed",
              javaType = "Integer")
    public static final String DOCKER_TIMEOUT = "CamelDockerTimeout";

    /**
     * Kill Container *
     */
    @Metadata(description = "For containerkill: the signal to send to the container, such as SIGTERM. Docker sends SIGKILL by"
                            + " default",
              javaType = "String")
    public static final String DOCKER_SIGNAL = "CamelDockerSignal";

    /**
     * Top Container *
     */
    @Metadata(description = "For containertop: the arguments of the ps command, such as aux. Docker uses -ef by default",
              javaType = "String")
    public static final String DOCKER_PS_ARGS = "CamelDockerPsArgs";

    /**
     * Build Image *
     */
    @Metadata(description = "For imagebuild: whether to build without the build cache", javaType = "Boolean")
    public static final String DOCKER_NO_CACHE = "CamelDockerNoCache";
    @Metadata(description = "For imagebuild: whether to suppress the verbose build output", javaType = "Boolean")
    public static final String DOCKER_QUIET = "CamelDockerQuiet";
    @Metadata(description = "For imagebuild: whether to remove the intermediate containers after a successful build. Docker"
                            + " removes them by default",
              javaType = "Boolean")
    public static final String DOCKER_REMOVE = "CamelDockerRemove";
    public static final String DOCKER_TAR_INPUT_STREAM = "CamelDockerTarInputStream";

    /**
     * Commit Container *
     */
    @Metadata(description = "For containercommit, containercreate and execcreate: whether to attach stderr",
              javaType = "Boolean")
    public static final String DOCKER_ATTACH_STD_ERR = "CamelDockerAttachStdErr";
    @Metadata(description = "For containercommit, containercreate and execcreate: whether to attach stdin",
              javaType = "Boolean")
    public static final String DOCKER_ATTACH_STD_IN = "CamelDockerAttachStdIn";
    @Metadata(description = "For containercommit, containercreate and execcreate: whether to attach stdout",
              javaType = "Boolean")
    public static final String DOCKER_ATTACH_STD_OUT = "CamelDockerAttachStdOut";
    @Metadata(description = "For containercommit: the author of the image", javaType = "String")
    public static final String DOCKER_AUTHOR = "CamelDockerAuthor";
    @Metadata(description = "For containercommit, containercreate and execcreate: the command to run, as a String[] or a String"
                            + " with the arguments separated by semicolons",
              javaType = "String or String[]")
    public static final String DOCKER_CMD = "CamelDockerCmd";
    public static final String DOCKER_COMMENT = "CamelDockerComment";
    @Metadata(description = "For containercommit and containercreate: whether to disable the networking of the container",
              javaType = "Boolean")
    public static final String DOCKER_DISABLE_NETWORK = "CamelDockerDisableNetwork";
    @Metadata(description = "For containercommit and containercreate: the environment variables in the form NAME=value, as a"
                            + " String[] or a String with the variables separated by semicolons",
              javaType = "String or String[]")
    public static final String DOCKER_ENV = "CamelDockerEnv";
    @Metadata(description = "The ports that the container exposes: an ExposedPorts for containercommit, an ExposedPort or"
                            + " ExposedPort[] for containercreate",
              javaType = "com.github.dockerjava.api.model.ExposedPorts or com.github.dockerjava.api.model.ExposedPort or com.github.dockerjava.api.model.ExposedPort[]")
    public static final String DOCKER_EXPOSED_PORTS = "CamelDockerExposedPorts";
    @Metadata(description = "For containercommit and containercreate: the host name of the container", javaType = "String")
    public static final String DOCKER_HOSTNAME = "CamelDockerHostname";
    @Metadata(description = "For containercommit: the commit message", javaType = "String")
    public static final String DOCKER_MESSAGE = "CamelDockerMessage";
    @Metadata(description = "For containercommit: the memory limit in bytes", javaType = "Integer")
    public static final String DOCKER_MEMORY = "CamelDockerMemory";
    @Metadata(description = "For containercommit and containercreate: the limit of the memory plus the swap in bytes",
              javaType = "Long or Integer")
    public static final String DOCKER_MEMORY_SWAP = "CamelDockerMemorySwap";
    @Metadata(description = "For containercommit: whether to keep stdin open", javaType = "Boolean")
    public static final String DOCKER_OPEN_STD_IN = "CamelDockerOpenStdIn";
    @Metadata(description = "For containercommit: whether to pause the container while it is committed", javaType = "Boolean")
    public static final String DOCKER_PAUSE = "CamelDockerPause";
    @Metadata(description = "For containercommit and containercreate: the port specs, as a String[] or a String with the specs"
                            + " separated by semicolons",
              javaType = "String or String[]")
    public static final String DOCKER_PORT_SPECS = "CamelDockerPortSpecs";
    @Metadata(description = "For containercommit and containercreate: whether to close stdin after the first attached client"
                            + " disconnects",
              javaType = "Boolean")
    public static final String DOCKER_STD_IN_ONCE = "CamelDockerStdInOnce";
    @Metadata(description = "For containercommit, containercreate, execcreate and execstart: whether to allocate a"
                            + " pseudo-TTY",
              javaType = "Boolean")
    public static final String DOCKER_TTY = "CamelDockerTty";
    @Metadata(description = "For containercommit and containercreate: the user that runs the commands in the container",
              javaType = "String")
    public static final String DOCKER_USER = "CamelDockerUser";
    @Metadata(description = "The volumes of the container: a Volumes for containercommit, a Volume or Volume[] for"
                            + " containercreate",
              javaType = "com.github.dockerjava.api.model.Volumes or com.github.dockerjava.api.model.Volume or com.github.dockerjava.api.model.Volume[]")
    public static final String DOCKER_VOLUMES = "CamelDockerVolumes";
    @Metadata(description = "For containercommit and containercreate: the working directory of the commands in the"
                            + " container",
              javaType = "String")
    public static final String DOCKER_WORKING_DIR = "CamelDockerWorkingDir";

    /**
     * Create Container *
     */
    @Metadata(description = "For containercreate: the CPU shares (relative weight) of the container", javaType = "Integer")
    public static final String DOCKER_CPU_SHARES = "CamelDockerCpuShares";
    @Metadata(description = "For containercreate: the DNS servers, as a String[] or a String with the servers separated by"
                            + " semicolons",
              javaType = "String or String[]")
    public static final String DOCKER_DNS = "CamelDockerDns";
    @Metadata(description = "For containercreate: the entrypoint, as a String[] or a String", javaType = "String or String[]")
    public static final String DOCKER_ENTRYPOINT = "CamelDockerEntryPoint";
    @Metadata(description = "For containercreate: the host configuration of the container. When set, it is applied first,"
                            + " then the individual host-config headers (CamelDockerCapAdd, CamelDockerCapDrop,"
                            + " CamelDockerCpuShares, CamelDockerDns, CamelDockerMemoryLimit, CamelDockerMemorySwap,"
                            + " CamelDockerBinds and CamelDockerVolumesFrom) apply their values on top of it."
                            + " Note that these headers modify the HostConfig object in-place; if the same object is"
                            + " shared across exchanges, changes from one exchange carry over to the next.",
              javaType = "com.github.dockerjava.api.model.HostConfig")
    public static final String DOCKER_HOST_CONFIG = "CamelDockerHostConfig";
    @Metadata(description = "For containercreate: the image to create the container from", javaType = "String")
    public static final String DOCKER_IMAGE = "CamelDockerImage";
    @Metadata(description = "For containercreate: the memory limit of the container in bytes", javaType = "Long")
    public static final String DOCKER_MEMORY_LIMIT = "CamelDockerMemoryLimit";
    @Metadata(description = "For containercreate: whether to keep stdin open", javaType = "Boolean")
    public static final String DOCKER_STD_IN_OPEN = "CamelDockerStdInOpen";
    @Metadata(description = "For containercreate: the containers whose volumes to mount, as a VolumesFrom or VolumesFrom[]",
              javaType = "com.github.dockerjava.api.model.VolumesFrom or com.github.dockerjava.api.model.VolumesFrom[]")
    public static final String DOCKER_VOLUMES_FROM = "CamelDockerVolumesFrom";
    @Metadata(description = "For containercreate: the domain name of the container", javaType = "String")
    public static final String DOCKER_DOMAIN_NAME = "CamelDockerDomainName";
    @Metadata(description = "For containercreate: the bind mounts of the container, as a Bind or Bind[]",
              javaType = "com.github.dockerjava.api.model.Bind or com.github.dockerjava.api.model.Bind[]")
    public static final String DOCKER_BINDS = "CamelDockerBinds";

    /**
     * Start Container *
     */
    @Metadata(description = "For containercreate: the Linux capabilities to add to the container, as a Capability or"
                            + " Capability[]",
              javaType = "com.github.dockerjava.api.model.Capability or com.github.dockerjava.api.model.Capability[]")
    public static final String DOCKER_CAP_ADD = "CamelDockerCapAdd";
    @Metadata(description = "For containercreate: the Linux capabilities to drop from the container, as a Capability or"
                            + " Capability[]",
              javaType = "com.github.dockerjava.api.model.Capability or com.github.dockerjava.api.model.Capability[]")
    public static final String DOCKER_CAP_DROP = "CamelDockerCapDrop";
    public static final String DOCKER_DEVICES = "CamelDockeDevices";
    public static final String DOCKER_DNS_SEARCH = "CamelDockerDnsSearch";
    public static final String DOCKER_LINKS = "CamelDockerLinks";
    public static final String DOCKER_LXC_CONF = "CamelDockerLxcConf";
    public static final String DOCKER_NETWORK_MODE = "CamelNetworkMode";
    public static final String DOCKER_PORT_BINDINGS = "CamelDockerPortBinding";
    public static final String DOCKER_PORTS = "CamelDockerPorts";
    public static final String DOCKER_PRIVILEGED = "CamelDockerDnsPrivileged";
    public static final String DOCKER_PUBLISH_ALL_PORTS = "CamelDockerPublishAllPorts";
    public static final String DOCKER_RESTART_POLICY = "CamelDockerRestartPolicy";

    /**
     * Create Network * Attach to Network * Remove Network *
     */
    @Metadata(description = "For networkcreate: the name of the network. For networkremove and networkconnect: the id or name"
                            + " of the network",
              javaType = "String")
    public static final String DOCKER_NETWORK = "CamelDockerNetwork";

    /**
     * Exec *
     */
    @Metadata(description = "For execstart: whether to detach from the command, so the operation does not wait for its"
                            + " output",
              javaType = "Boolean")
    public static final String DOCKER_DETACH = "CamelDockerDetach";
    @Metadata(description = "For execstart: the id of the exec instance that execcreate created", javaType = "String")
    public static final String DOCKER_EXEC_ID = "CamelDockerExecId";

    static {
        DOCKER_DEFAULT_PARAMETERS.put(DOCKER_CERT_PATH, String.class);
        DOCKER_DEFAULT_PARAMETERS.put(DOCKER_CLIENT_PROFILE, String.class);
        DOCKER_DEFAULT_PARAMETERS.put(DOCKER_EMAIL, String.class);
        DOCKER_DEFAULT_PARAMETERS.put(DOCKER_HOST, String.class);
        DOCKER_DEFAULT_PARAMETERS.put(DOCKER_PASSWORD, String.class);
        DOCKER_DEFAULT_PARAMETERS.put(DOCKER_PORT, Integer.class);
        DOCKER_DEFAULT_PARAMETERS.put(DOCKER_SECURE, Boolean.class);
        DOCKER_DEFAULT_PARAMETERS.put(DOCKER_SERVER_ADDRESS, String.class);
        DOCKER_DEFAULT_PARAMETERS.put(DOCKER_USERNAME, String.class);
        DOCKER_DEFAULT_PARAMETERS.put(DOCKER_CMD_EXEC_FACTORY, String.class);
    }

    private DockerConstants() {
        // Helper class
    }

}
