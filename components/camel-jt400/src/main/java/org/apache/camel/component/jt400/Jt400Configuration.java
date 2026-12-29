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
package org.apache.camel.component.jt400;

import java.beans.PropertyVetoException;
import java.net.URI;
import java.net.URISyntaxException;
import java.util.Arrays;

import com.ibm.as400.access.AS400;
import com.ibm.as400.access.AS400ConnectionPool;
import com.ibm.as400.access.ConnectionPoolException;
import com.ibm.as400.access.MessageQueue;
import org.apache.camel.RuntimeCamelException;
import org.apache.camel.spi.Metadata;
import org.apache.camel.spi.UriParam;
import org.apache.camel.spi.UriParams;
import org.apache.camel.spi.UriPath;
import org.apache.camel.util.ObjectHelper;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

@UriParams
public class Jt400Configuration {

    /**
     * SearchTypes for reading from Keyed Data Queues
     */
    public enum SearchType {
        EQ,
        NE,
        LT,
        LE,
        GT,
        GE
    }

    /**
     * Enumeration of supported data formats
     */
    public enum Format {

        /**
         * Using <code>String</code> for transferring data
         */
        text,

        /**
         * Using <code>byte[]</code> for transferring data
         */
        binary
    }

    public enum MessageAction {
        /**
         * Keep the message in the message queue and mark it as an old message
         */
        OLD(MessageQueue.OLD),
        /**
         * Remove the message from the message queue
         */
        REMOVE(MessageQueue.REMOVE),
        /**
         * Keep the message in the message queue without changing its new or old designation
         */
        SAME(MessageQueue.SAME);

        private final String jt400Value;

        private MessageAction(final String jt400Value) {
            this.jt400Value = jt400Value;
        }

        /**
         * Returns the string literal value that can be used for APIs from the JTOpen (jt400) libraries
         *
         * @return a value suitable for use with jt400 libraries
         */
        public String getJt400Value() {
            return jt400Value;
        }
    }

    /**
     * Logging tool.
     */
    private static final Logger LOG = LoggerFactory.getLogger(Jt400Configuration.class);

    /**
     * Constant used to specify that the default system CCSID be used (a negative CCSID is otherwise invalid).
     */
    public static final int DEFAULT_SYSTEM_CCSID = -1;

    private final AS400ConnectionPool connectionPool;

    @UriParam(label = "security", security = "secret",
              description = "The user profile to sign on to the IBM i system with. It can also be given in the user info"
                            + " of the endpoint URI, as in jt400://userID:password@systemName/objectPath.")
    private String userID;

    @UriParam(label = "security", security = "secret",
              description = "The password of the user profile. It can also be given in the user info of the endpoint URI,"
                            + " as in jt400://userID:password@systemName/objectPath.")
    private String password;

    // the user profile and the password given in the user info of the endpoint URI (the alternative syntax), if any
    private final String userInfoUserID;
    private final String userInfoPassword;

    @UriPath(label = "security", description = "The host name or IP address of the IBM i system.")
    @Metadata(required = true)
    private String systemName;

    @UriParam(label = "security",
              description = "Whether to connect to the IBM i system with SSL/TLS, using a secure connection (SecureAS400) from"
                            + " the AS400ConnectionPool.")
    private boolean secured;

    @UriPath(description = "The integrated file system path of the object on the IBM i system, such as"
                           + " /QSYS.LIB/MYLIB.LIB/MYQUEUE.DTAQ. The suffix of the object name (not case-sensitive) selects"
                           + " what the endpoint works with: .DTAQ a data queue, .MSGQ a message queue, .PGM a program call"
                           + " and .SRVPGM a service program call. A program or service program call is a producer only.")
    @Metadata(required = true)
    private String objectPath;

    // derived from the suffix of the object path by the component, not an option of its own
    private Jt400Type type;

    @UriParam(description = "The CCSID that the connection to the IBM i system converts text with: the messages of a"
                            + " message queue, the text parameters of a program call and, unless dataQueueCcsid is set,"
                            + " the text entries and keys of a data queue. When not set, the CCSID of the user profile on"
                            + " the IBM i system is used.")
    private int ccsid = DEFAULT_SYSTEM_CCSID;

    @UriParam(defaultValue = "text",
              description = "The data format of the entries and keys of a data queue, and of the output parameters of a"
                            + " program call: text for a String, binary for a byte array. A message queue always uses"
                            + " text.")
    private Format format = Format.text;

    @UriParam(description = "Whether the IBM Toolbox for Java may show GUI prompts when it signs on to the IBM i system, such"
                            + " as a sign-on dialog, a change password dialog or an error dialog. When false, an error or"
                            + " missing sign-on information causes an exception instead.")
    private boolean guiAvailable;

    @UriParam(description = "Whether the data queue is a keyed data queue (KeyedDataQueue) instead of a sequential data"
                            + " queue (DataQueue). The producer takes the key of each entry from the CamelJt400Key header,"
                            + " and the consumer reads the entries whose key matches searchKey and searchType.")
    private boolean keyed;

    @UriParam(description = "The key that the consumer of a keyed data queue compares the key of each entry with, using"
                            + " searchType. Required for the consumer of a keyed data queue. The key is converted with the"
                            + " CCSID of the data queue (also with format binary) and padded with zero bytes to the key"
                            + " length of the data queue.")
    private String searchKey;

    @UriParam(label = "consumer", defaultValue = "EQ",
              description = "How the consumer of a keyed data queue compares the key of each entry with searchKey: EQ"
                            + " (equal), NE (not equal), LT (less than), LE (less than or equal), GT (greater than) or GE"
                            + " (greater than or equal).")
    private SearchType searchType = SearchType.EQ;

    @UriParam(label = "producer",
              description = "The 0-based indexes of the program parameters that are output parameters, as a"
                            + " comma-separated list in any order. An output parameter whose value in the message body is"
                            + " not null is also an input parameter. When not set, all parameters are input parameters.")
    private String outputFieldsIdx;

    @UriParam(label = "producer",
              description = "The length in bytes of each program parameter as in the IBM i program definition, as a"
                            + " comma-separated list in parameter order. A length is needed for each output parameter and"
                            + " for each text or byte array input parameter; an int input parameter uses 4 bytes and a"
                            + " long input parameter 8 bytes.")
    private String fieldsLength;

    private Integer[] outputFieldsIdxArray;

    private Integer[] outputFieldsLengthArray;

    @UriParam(label = "consumer", defaultValue = "30000",
              description = "How long, in milliseconds, each poll of the consumer waits for an entry on the data queue or"
                            + " a message on the message queue. The IBM Toolbox for Java waits in whole seconds, so the"
                            + " value is rounded down to seconds: a value below 1000 does not wait, and a negative value"
                            + " waits until an entry or message arrives.")
    private int readTimeout = 30000;

    @UriParam(label = "consumer",
              description = "The CCSID that the text entries and the keys of the data queue are converted with, when"
                            + " writing and when reading. When not set, the CCSID of the connection is used (see ccsid).")
    private int dataQueueCcsid = DEFAULT_SYSTEM_CCSID;

    @UriParam(label = "producer",
              description = "The name of the procedure to call in the service program, when the object path ends with"
                            + " .SRVPGM. The name is case-sensitive. The return value of the procedure is not received.")
    private String procedureName;

    @UriParam(label = "consumer", defaultValue = "OLD",
              description = "What happens to a message on the message queue when the consumer receives it: OLD keeps it"
                            + " and marks it as old, REMOVE removes it, and SAME keeps it without changing its new or old"
                            + " designation. With SAME the consumer remembers the key of the message it received, and"
                            + " receives the message after it on the next poll.")
    private MessageAction messageAction = MessageAction.OLD;

    @UriParam(label = "consumer", defaultValue = "true",
              description = "Whether the consumer sets the CamelJt400MessageReplyToKey header for the inquiry messages it"
                            + " receives. When such a message is then sent to a producer of the same message queue, the"
                            + " producer replies to the inquiry message with the message body instead of sending a new"
                            + " message. The reply needs a valid message key, so it does not work with messageAction"
                            + " REMOVE.")
    private boolean sendingReply = true;

    public Jt400Configuration(String endpointUri, AS400ConnectionPool connectionPool) throws URISyntaxException {
        ObjectHelper.notNull(endpointUri, "endpointUri", this);
        ObjectHelper.notNull(connectionPool, "connectionPool", this);

        URI uri = new URI(endpointUri);
        // the user info is optional: the user profile and the password can be given as the userID and password options
        // instead, which Camel sets after this constructor (see validateCredentials)
        String userInfo = uri.getUserInfo();
        String user = null;
        String pwd = null;
        if (userInfo != null) {
            int idx = userInfo.indexOf(':');
            if (idx < 0) {
                user = userInfo;
            } else {
                user = userInfo.substring(0, idx);
                pwd = userInfo.substring(idx + 1);
            }
        }
        userInfoUserID = ObjectHelper.isEmpty(user) ? null : user;
        userInfoPassword = ObjectHelper.isEmpty(pwd) ? null : pwd;
        userID = userInfoUserID;
        password = userInfoPassword;
        systemName = uri.getHost();
        objectPath = uri.getPath();

        this.connectionPool = connectionPool;
    }

    /**
     * Checks the user profile and the password, after the options of the endpoint are set: each is taken from the
     * userID and password options, or from the user info of the endpoint URI. Fails when neither gives one, or when
     * both give a different value.
     *
     * @throws IllegalArgumentException if the user profile or the password is missing or given twice with different
     *                                  values
     */
    public void validateCredentials() {
        checkSameValue("userID", userInfoUserID, userID);
        checkSameValue("password", userInfoPassword, password);
        if (ObjectHelper.isEmpty(userID)) {
            throw new IllegalArgumentException(
                    "The jt400 endpoint needs the user profile to sign on with: set the userID option, as in"
                                               + " jt400://systemName/objectPath?userID=...&password=..., or give it before"
                                               + " the system name, as in jt400://userID:password@systemName/objectPath");
        }
        if (ObjectHelper.isEmpty(password)) {
            throw new IllegalArgumentException(
                    "The jt400 endpoint needs the password of the user profile: set the password option, as in"
                                               + " jt400://systemName/objectPath?userID=...&password=..., or give it before"
                                               + " the system name, as in jt400://userID:password@systemName/objectPath");
        }
    }

    private static void checkSameValue(String name, String fromUserInfo, String value) {
        // never include the values in the message, as one of them can be the password
        if (fromUserInfo != null && !fromUserInfo.equals(value)) {
            throw new IllegalArgumentException(
                    "The jt400 endpoint has two different values for " + name + ": one in the user info before the system"
                                               + " name and another in the " + name + " option. Give it only once.");
        }
    }

    public Jt400Type getType() {
        return type;
    }

    /**
     * Whether to work with a data queue, a message queue, a program or a service program. The component sets this from
     * the suffix of the object path.
     */
    public void setType(Jt400Type type) {
        this.type = type;
    }

    public String getSystemName() {
        return systemName;
    }

    /**
     * The host name or IP address of the IBM i system.
     */
    public void setSystemName(String systemName) {
        this.systemName = systemName;
    }

    public String getUserID() {
        return userID;
    }

    /**
     * The user profile to sign on to the IBM i system with. It can also be given in the user info of the endpoint URI,
     * as in jt400://userID:password@systemName/objectPath.
     */
    public void setUserID(String userID) {
        this.userID = userID;
    }

    public String getPassword() {
        return password;
    }

    /**
     * The password of the user profile. It can also be given in the user info of the endpoint URI, as in
     * jt400://userID:password@systemName/objectPath.
     */
    public void setPassword(String password) {
        this.password = password;
    }

    public String getObjectPath() {
        return objectPath;
    }

    /**
     * The integrated file system path of the object on the IBM i system, such as /QSYS.LIB/MYLIB.LIB/MYQUEUE.DTAQ. The
     * suffix of the object name (not case-sensitive) selects what the endpoint works with: .DTAQ a data queue, .MSGQ a
     * message queue, .PGM a program call and .SRVPGM a service program call. A program or service program call is a
     * producer only.
     */
    public void setObjectPath(String objectPath) {
        this.objectPath = objectPath;
    }

    // Options

    /**
     * Returns the CCSID to use for the connection with the IBM i system. Returns -1 if the CCSID to use is the default
     * system CCSID.
     */
    public int getCssid() {
        return ccsid;
    }

    /**
     * The CCSID that the connection to the IBM i system converts text with: the messages of a message queue, the text
     * parameters of a program call and, unless dataQueueCcsid is set, the text entries and keys of a data queue. When
     * not set, the CCSID of the user profile on the IBM i system is used.
     */
    public void setCcsid(int ccsid) {
        this.ccsid = (ccsid < 0) ? DEFAULT_SYSTEM_CCSID : ccsid;
    }

    public Format getFormat() {
        return format;
    }

    /**
     * The data format of the entries and keys of a data queue, and of the output parameters of a program call: text for
     * a String, binary for a byte array. A message queue always uses text.
     */
    public void setFormat(Format format) {
        ObjectHelper.notNull(format, "format", this);
        this.format = format;
    }

    public boolean isGuiAvailable() {
        return guiAvailable;
    }

    /**
     * Whether the IBM Toolbox for Java may show GUI prompts when it signs on to the IBM i system, such as a sign-on
     * dialog, a change password dialog or an error dialog. When false, an error or missing sign-on information causes
     * an exception instead.
     */
    public void setGuiAvailable(boolean guiAvailable) {
        this.guiAvailable = guiAvailable;
    }

    public int getCcsid() {
        return ccsid;
    }

    public boolean isKeyed() {
        return keyed;
    }

    /**
     * Whether the data queue is a keyed data queue (KeyedDataQueue) instead of a sequential data queue (DataQueue). The
     * producer takes the key of each entry from the CamelJt400Key header, and the consumer reads the entries whose key
     * matches searchKey and searchType.
     */
    public void setKeyed(boolean keyed) {
        this.keyed = keyed;
    }

    public String getSearchKey() {
        return searchKey;
    }

    /**
     * The key that the consumer of a keyed data queue compares the key of each entry with, using searchType. Required
     * for the consumer of a keyed data queue. The key is converted with the CCSID of the data queue (also with format
     * binary) and padded with zero bytes to the key length of the data queue.
     */
    public void setSearchKey(String searchKey) {
        this.searchKey = searchKey;
    }

    public SearchType getSearchType() {
        return searchType;
    }

    /**
     * How the consumer of a keyed data queue compares the key of each entry with searchKey: EQ (equal), NE (not equal),
     * LT (less than), LE (less than or equal), GT (greater than) or GE (greater than or equal).
     */
    public void setSearchType(SearchType searchType) {
        this.searchType = searchType;
    }

    public Integer[] getOutputFieldsIdxArray() {
        return outputFieldsIdxArray;
    }

    public boolean isSecured() {
        return secured;
    }

    /**
     * Whether to connect to the IBM i system with SSL/TLS, using a secure connection (SecureAS400) from the
     * AS400ConnectionPool.
     */
    public void setSecured(boolean secured) {
        this.secured = secured;
    }

    /**
     * Specifies which fields (program parameters) are output parameters.
     */
    public void setOutputFieldsIdxArray(Integer[] outputFieldsIdxArray) {
        this.outputFieldsIdxArray = outputFieldsIdxArray;
    }

    public Integer[] getOutputFieldsLengthArray() {
        return outputFieldsLengthArray;
    }

    /**
     * Specifies the fields (program parameters) length as in the IBM i program definition.
     */
    public void setOutputFieldsLengthArray(Integer[] outputFieldsLengthArray) {
        this.outputFieldsLengthArray = outputFieldsLengthArray;
    }

    public int getReadTimeout() {
        return readTimeout;
    }

    /**
     * How long, in milliseconds, each poll of the consumer waits for an entry on the data queue or a message on the
     * message queue. The IBM Toolbox for Java waits in whole seconds, so the value is rounded down to seconds: a value
     * below 1000 does not wait, and a negative value waits until an entry or message arrives.
     */
    public void setReadTimeout(int readTimeout) {
        this.readTimeout = readTimeout;
    }

    public int getDataQueueCcsid() {
        return dataQueueCcsid;
    }

    /**
     * The CCSID that the text entries and the keys of the data queue are converted with, when writing and when reading.
     * When not set, the CCSID of the connection is used (see ccsid).
     */
    public void setDataQueueCcsid(int dataQueueCcsid) {
        this.dataQueueCcsid = (dataQueueCcsid < 0) ? DEFAULT_SYSTEM_CCSID : dataQueueCcsid;
    }

    public String getProcedureName() {
        return procedureName;
    }

    /**
     * The name of the procedure to call in the service program, when the object path ends with .SRVPGM. The name is
     * case-sensitive. The return value of the procedure is not received.
     */
    public void setProcedureName(String procedureName) {
        this.procedureName = procedureName;
    }

    public MessageAction getMessageAction() {
        return messageAction;
    }

    /**
     * What happens to a message on the message queue when the consumer receives it: OLD keeps it and marks it as old,
     * REMOVE removes it, and SAME keeps it without changing its new or old designation. With SAME the consumer
     * remembers the key of the message it received, and receives the message after it on the next poll.
     */
    public void setMessageAction(MessageAction messageAction) {
        this.messageAction = messageAction;
    }

    public boolean isSendingReply() {
        return this.sendingReply;
    }

    /**
     * Whether the consumer sets the CamelJt400MessageReplyToKey header for the inquiry messages it receives. When such
     * a message is then sent to a producer of the same message queue, the producer replies to the inquiry message with
     * the message body instead of sending a new message. The reply needs a valid message key, so it does not work with
     * messageAction REMOVE.
     */
    public void setSendingReply(boolean sendingReply) {
        this.sendingReply = sendingReply;
    }

    public String getOutputFieldsIdx() {
        return outputFieldsIdx;
    }

    /**
     * The 0-based indexes of the program parameters that are output parameters, as a comma-separated list in any order.
     * An output parameter whose value in the message body is not null is also an input parameter. When not set, all
     * parameters are input parameters.
     */
    public void setOutputFieldsIdx(String outputFieldsIdx) {
        this.outputFieldsIdx = outputFieldsIdx;
        if (outputFieldsIdx != null) {
            String[] outputArray = outputFieldsIdx.split(",");
            outputFieldsIdxArray = new Integer[outputArray.length];
            for (int i = 0; i < outputArray.length; i++) {
                String str = outputArray[i].trim();
                outputFieldsIdxArray[i] = Integer.parseInt(str);
            }
        }
    }

    public String getFieldsLength() {
        return fieldsLength;
    }

    /**
     * The length in bytes of each program parameter as in the IBM i program definition, as a comma-separated list in
     * parameter order. A length is needed for each output parameter and for each text or byte array input parameter; an
     * int input parameter uses 4 bytes and a long input parameter 8 bytes.
     */
    public void setFieldsLength(String fieldsLength) {
        this.fieldsLength = fieldsLength;
        if (fieldsLength != null) {
            String[] outputArray = fieldsLength.split(",");
            outputFieldsLengthArray = new Integer[outputArray.length];
            for (int i = 0; i < outputArray.length; i++) {
                String str = outputArray[i].trim();
                outputFieldsLengthArray[i] = Integer.parseInt(str);
            }
        }
    }

    // AS400 connections

    /**
     * Obtains an {@code AS400} object that connects to this endpoint. Since these objects represent limited resources,
     * clients have the responsibility of {@link #releaseConnection(AS400) releasing them} when done.
     *
     * @return an {@code AS400} object that connects to this endpoint
     */
    public AS400 getConnection() {
        AS400 system = null;
        try {
            if (LOG.isDebugEnabled()) {
                LOG.debug("Getting an AS400 object for '{}/{}' from {}.", systemName, userID, connectionPool);
            }

            // the password is passed as a char[] (the String variants are deprecated), and cleared afterwards
            char[] pwd = password != null ? password.toCharArray() : null;
            try {
                if (isSecured()) {
                    system = connectionPool.getSecureConnection(systemName, userID, pwd);
                } else {
                    system = connectionPool.getConnection(systemName, userID, pwd);
                }
            } finally {
                if (pwd != null) {
                    Arrays.fill(pwd, '\0');
                }
            }

            // the CCSID cannot be changed once the AS400 object has connected (its properties are then frozen),
            // which is the case for an object that is reused from the pool: it got the CCSID on its first use
            if (ccsid != DEFAULT_SYSTEM_CCSID && !system.arePropertiesFrozen()) {
                system.setCcsid(ccsid);
            }
            try {
                system.setGuiAvailable(guiAvailable);
            } catch (PropertyVetoException e) {
                LOG.warn("Failed to disable IBM i prompting in the environment running Camel. This exception will be ignored.",
                        e);
            }
            return system; // Not null here.
        } catch (ConnectionPoolException e) {
            throw new RuntimeCamelException(
                    String.format("Unable to obtain an IBM i connection for system name '%s' and user ID '%s'", systemName,
                            userID),
                    e);
        } catch (PropertyVetoException e) {
            throw new RuntimeCamelException("Unable to set the CSSID to use with " + system, e);
        }
    }

    /**
     * Releases a previously obtained {@code AS400} object from use.
     *
     * @param connection a previously obtained {@code AS400} object to release
     */
    public void releaseConnection(AS400 connection) {
        ObjectHelper.notNull(connection, "connection", this);
        connectionPool.returnConnectionToPool(connection);
    }

}
