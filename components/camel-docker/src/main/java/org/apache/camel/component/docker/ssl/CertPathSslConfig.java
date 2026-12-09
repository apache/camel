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
package org.apache.camel.component.docker.ssl;

import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;

import javax.net.ssl.SSLContext;

import com.github.dockerjava.api.exception.DockerClientException;
import com.github.dockerjava.core.LocalDirectorySSLConfig;
import com.github.dockerjava.core.SSLConfig;
import org.apache.camel.util.ObjectHelper;

/**
 * The {@link SSLConfig} of a TLS connection to the Docker daemon, with the CA certificate, the certificate and the key
 * of the client in the files {@code ca.pem}, {@code cert.pem} and {@code key.pem} of a directory.
 * <p>
 * The {@link LocalDirectorySSLConfig} of docker-java gives no SSL context when one of these files is missing, and the
 * client then connects without TLS. This config fails instead: the constructor checks that the files are there, and
 * {@link #getSSLContext()} throws a {@link DockerClientException} when they are no longer there when a connection is
 * opened.
 */
public class CertPathSslConfig implements SSLConfig {

    static final List<String> FILES = List.of("ca.pem", "cert.pem", "key.pem");

    private final String certPath;
    private final LocalDirectorySSLConfig delegate;

    /**
     * @param  certPath                 the directory with the files {@code ca.pem}, {@code cert.pem} and
     *                                  {@code key.pem}
     * @throws IllegalArgumentException when certPath is not set, is not a directory, or misses one of these files
     */
    public CertPathSslConfig(String certPath) {
        if (ObjectHelper.isEmpty(certPath)) {
            throw new IllegalArgumentException("certPath must be specified when secure or tlsVerify is enabled");
        }
        Path dir = Path.of(certPath);
        if (!Files.isDirectory(dir)) {
            throw new IllegalArgumentException(
                    "certPath " + certPath + " must be a directory with the files " + String.join(", ", FILES));
        }
        List<String> missing = FILES.stream()
                .filter(file -> !Files.isRegularFile(dir.resolve(file)) || !Files.isReadable(dir.resolve(file)))
                .toList();
        if (!missing.isEmpty()) {
            throw new IllegalArgumentException(
                    "certPath " + certPath + " has no readable " + String.join(", ", missing) + " file(s): the files "
                                               + String.join(", ", FILES) + " are needed to connect with TLS");
        }
        this.certPath = certPath;
        this.delegate = new LocalDirectorySSLConfig(certPath);
    }

    public String getCertPath() {
        return certPath;
    }

    @Override
    public SSLContext getSSLContext() {
        SSLContext context = delegate.getSSLContext();
        if (context == null) {
            throw new DockerClientException(
                    "Cannot connect with TLS: certPath " + certPath + " must contain the files " + String.join(", ", FILES));
        }
        return context;
    }

    @Override
    public String toString() {
        return "CertPathSslConfig{certPath=" + certPath + "}";
    }
}
