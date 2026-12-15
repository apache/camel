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
package org.apache.camel.component.file.remote;

import java.net.URI;

import org.apache.camel.spi.UriParam;
import org.apache.camel.spi.UriParams;

/**
 * FTP configuration
 */
@UriParams
public class FtpConfiguration extends RemoteFileConfiguration {

    public static final int DEFAULT_FTP_PORT = 21;

    @UriParam(label = "security", security = "secret",
              description = "The account to log in with, sent with the FTP ACCT command when the server asks for an account"
                            + " after the password. Without a username, Camel logs in as anonymous with this account.")
    private String account;
    @UriParam(label = "advanced",
              description = "The range of local ports that the client listens on for data connections in active mode, as"
                            + " minPort-maxPort with both ports included, for example 10000-19999. Each data connection"
                            + " uses a random port of the range. Not used in passive mode.")
    private String activePortRange;
    @UriParam(label = "producer,advanced",
              description = "The permissions to set on each uploaded file, such as 640. Camel sends"
                            + " the command SITE CHMOD with this value after the upload, and does not check the reply of"
                            + " the server.")
    private String chmod;
    @UriParam(label = "consumer,advanced",
              description = "Whether the FTP server lists the entries of a directory with their absolute paths instead of"
                            + " their names. Some FTP servers do so: enable this option for them, and the consumer uses"
                            + " the last segment of each path as the name of the file or directory.")
    private boolean handleDirectoryParserAbsoluteResult;

    public FtpConfiguration() {
        setProtocol("ftp");
    }

    public FtpConfiguration(URI uri) {
        super(uri);
    }

    @Override
    protected void setDefaultPort() {
        setPort(DEFAULT_FTP_PORT);
    }

    public String getAccount() {
        return account;
    }

    /**
     * The account to log in with, sent with the FTP ACCT command when the server asks for an account after the
     * password. Without a username, Camel logs in as anonymous with this account.
     */
    public void setAccount(String account) {
        this.account = account;
    }

    public String getActivePortRange() {
        return activePortRange;
    }

    /**
     * The range of local ports that the client listens on for data connections in active mode, as minPort-maxPort with
     * both ports included, for example 10000-19999. Each data connection uses a random port of the range. Not used in
     * passive mode.
     */
    public void setActivePortRange(String activePortRange) {
        this.activePortRange = activePortRange;
    }

    /**
     * The permissions to set on each uploaded file, such as 640. Camel sends the command SITE CHMOD with this value
     * after the upload, and does not check the reply of the server.
     */
    public void setChmod(String chmod) {
        this.chmod = chmod;
    }

    public String getChmod() {
        return chmod;
    }

    public boolean isHandleDirectoryParserAbsoluteResult() {
        return handleDirectoryParserAbsoluteResult;
    }

    /**
     * Whether the FTP server lists the entries of a directory with their absolute paths instead of their names. Some
     * FTP servers do so: enable this option for them, and the consumer uses the last segment of each path as the name
     * of the file or directory.
     */
    public void setHandleDirectoryParserAbsoluteResult(boolean handleDirectoryParserAbsoluteResult) {
        this.handleDirectoryParserAbsoluteResult = handleDirectoryParserAbsoluteResult;
    }
}
