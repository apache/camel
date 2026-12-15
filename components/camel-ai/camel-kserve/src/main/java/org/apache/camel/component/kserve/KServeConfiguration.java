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
package org.apache.camel.component.kserve;

import io.grpc.ChannelCredentials;
import org.apache.camel.RuntimeCamelException;
import org.apache.camel.spi.Configurer;
import org.apache.camel.spi.UriParam;
import org.apache.camel.spi.UriParams;

@UriParams
@Configurer
public class KServeConfiguration implements Cloneable {

    @UriParam(label = "common", defaultValue = "localhost:8001",
              description = "The gRPC target of the model server that the channel connects to: host:port, which gRPC"
                            + " resolves with DNS, or a gRPC name resolver URI such as dns:///host:port")
    private String target = "localhost:8001";

    @UriParam(label = "security",
              description = "The gRPC ChannelCredentials of the channel to the model server, such as a"
                            + " TlsChannelCredentials for TLS or a CompositeChannelCredentials that adds CallCredentials"
                            + " with a token. When not set, the channel uses InsecureChannelCredentials: plaintext,"
                            + " without TLS")
    private ChannelCredentials credentials;

    @UriParam(label = "common",
              description = "The name of the model that the infer, model/ready and model/metadata apis call. The"
                            + " CamelKServeModelName header overrides it, and a model name set in the protobuf request"
                            + " of the body overrides both. The server apis do not use it")
    private String modelName;

    @UriParam(label = "common",
              description = "The version of the model that the infer, model/ready and model/metadata apis call. When"
                            + " no version is given, the server chooses one by its own version policy. The"
                            + " CamelKServeModelVersion header overrides it, and a model version set in the protobuf"
                            + " request of the body overrides both")
    private String modelVersion;

    @UriParam(label = "advanced", defaultValue = "0",
              description = "The deadline in milliseconds for each gRPC call. Zero leaves the deadline unset.")
    private long rpcDeadline;

    public long getRpcDeadline() {
        return rpcDeadline;
    }

    /**
     * The deadline in milliseconds for each gRPC call. Zero leaves the deadline unset.
     */
    public void setRpcDeadline(long rpcDeadline) {
        if (rpcDeadline < 0) {
            throw new IllegalArgumentException("rpcDeadline must be zero or greater");
        }
        this.rpcDeadline = rpcDeadline;
    }

    public String getTarget() {
        return target;
    }

    /**
     * The gRPC target of the model server that the channel connects to: host:port, which gRPC resolves with DNS, or a
     * gRPC name resolver URI such as dns:///host:port
     */
    public void setTarget(String target) {
        this.target = target;
    }

    public ChannelCredentials getCredentials() {
        return credentials;
    }

    /**
     * The gRPC ChannelCredentials of the channel to the model server, such as a TlsChannelCredentials for TLS or a
     * CompositeChannelCredentials that adds CallCredentials with a token. When not set, the channel uses
     * InsecureChannelCredentials: plaintext, without TLS
     */
    public void setCredentials(ChannelCredentials credentials) {
        this.credentials = credentials;
    }

    public String getModelName() {
        return modelName;
    }

    /**
     * The name of the model that the infer, model/ready and model/metadata apis call. The CamelKServeModelName header
     * overrides it, and a model name set in the protobuf request of the body overrides both. The server apis do not use
     * it
     */
    public void setModelName(String modelName) {
        this.modelName = modelName;
    }

    public String getModelVersion() {
        return modelVersion;
    }

    /**
     * The version of the model that the infer, model/ready and model/metadata apis call. When no version is given, the
     * server chooses one by its own version policy. The CamelKServeModelVersion header overrides it, and a model
     * version set in the protobuf request of the body overrides both
     */
    public void setModelVersion(String modelVersion) {
        this.modelVersion = modelVersion;
    }

    public KServeConfiguration copy() {
        try {
            return (KServeConfiguration) clone();
        } catch (CloneNotSupportedException e) {
            throw new RuntimeCamelException(e);
        }
    }
}
