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
package org.apache.camel.component.mail;

import java.net.URI;
import java.util.HashMap;
import java.util.Map;
import java.util.Properties;

import jakarta.mail.Message;
import jakarta.mail.PasswordAuthentication;
import jakarta.mail.Session;

import javax.net.ssl.SSLContext;

import org.apache.camel.CamelContext;
import org.apache.camel.RuntimeCamelException;
import org.apache.camel.spi.Metadata;
import org.apache.camel.spi.UriParam;
import org.apache.camel.spi.UriParams;
import org.apache.camel.spi.UriPath;
import org.apache.camel.support.jsse.SSLContextParameters;
import org.apache.camel.util.ObjectHelper;

import static org.apache.camel.component.mail.MailConstants.MAIL_GENERATE_MISSING_ATTACHMENT_NAMES_NEVER;
import static org.apache.camel.component.mail.MailConstants.MAIL_HANDLE_DUPLICATE_ATTACHMENT_NAMES_NEVER;

/**
 * Represents the configuration data for communicating over email
 */
@UriParams
public class MailConfiguration implements Cloneable {

    private transient ClassLoader applicationClassLoader;
    private transient Map<Message.RecipientType, String> recipients = new HashMap<>();

    // protocol is implied by component name, so it should not be in UriPath
    private transient String protocol;

    @UriPath(description = "The mail server host name")
    @Metadata(required = true)
    private String host;
    @UriPath(description = "The port of the mail server. When not set, the default port of the protocol is used: 25 for"
                           + " smtp, 465 for smtps, 110 for pop3, 995 for pop3s, 143 for imap and 993 for imaps.")
    private int port = -1;
    @UriParam(label = "security", security = "secret",
              description = "The user name to log in to the mail server. It is not used for the login when an"
                            + " authenticator is set. For the producer, when no to, cc or bcc recipient is configured,"
                            + " it also defaults the to option to this user name, adding an at sign and the host when the"
                            + " user name has no at sign. The default is applied lazily when the endpoint is created.")
    private String username;
    @UriParam(label = "security", security = "secret",
              description = "The password to log in to the mail server. Ignored when an authenticator is set.")
    private String password;
    @UriParam(description = "The Subject of the message being sent. The Subject message header is ignored unless "
                            + "useHeaderSubject=true, in which case it overrides this option.")
    @Metadata(label = "producer")
    private String subject;
    @UriParam(description = "A custom JavaMailSender that the producer sends the mails with. Camel sets the host, port,"
                            + " username, password, authenticator, protocol and Jakarta Mail session on it where it has"
                            + " none. The default DefaultJavaMailSender connects a Transport for each mail it sends. The"
                            + " consumer does not use it.")
    @Metadata(label = "producer,advanced")
    private JavaMailSender javaMailSender;
    @UriParam(label = "advanced",
              description = "A jakarta.mail.Session to use instead of the one Camel creates, for example a session"
                            + " managed by an application server. Camel then does not apply javaMailProperties,"
                            + " additionalJavaMailProperties, connectionTimeout, sslContextParameters and debugMode, and"
                            + " the producer takes the host and port from the mail.smtp.host (or mail.smtps.host) and"
                            + " mail.smtp.port (or mail.smtps.port) properties of the session when they are set. The"
                            + " username and password options are still used to connect.")
    private Session session;
    @UriParam(defaultValue = "true", label = "consumer,advanced",
              description = "Whether the consumer maps the mail to the Camel message: the content of the mail becomes"
                            + " the body (a String for a text mail, a Multipart for a multipart mail) and the attachments"
                            + " become Camel attachments, all read from the server when the mail is polled. When false, the"
                            + " body is the jakarta.mail.Message itself, no attachments are extracted, and the content is"
                            + " read only when the route reads it. In both cases the mail headers become Camel headers.")
    private boolean mapMailMessage = true;
    @UriParam(defaultValue = MailConstants.MAIL_DEFAULT_FROM, label = "producer",
              description = "The From address of the mails the producer sends. The From header of the message is"
                            + " ignored unless useHeaderFrom=true.")
    private String from = MailConstants.MAIL_DEFAULT_FROM;
    @UriParam(label = "producer",
              description = "The To recipients of the mails the producer sends, separated by comma or semicolon."
                            + " Ignored when useHeaderRecipients=true and the message has a To, Cc or Bcc header.")
    private String to;
    @UriParam(label = "producer",
              description = "The Cc recipients of the mails the producer sends, separated by comma or semicolon."
                            + " Ignored when useHeaderRecipients=true and the message has a To, Cc or Bcc header.")
    private String cc;
    @UriParam(label = "producer",
              description = "The Bcc recipients of the mails the producer sends, separated by comma or semicolon."
                            + " Ignored when useHeaderRecipients=true and the message has a To, Cc or Bcc header.")
    private String bcc;
    @UriParam(defaultValue = MailConstants.MAIL_DEFAULT_FOLDER, label = "consumer,advanced",
              description = "The name of the folder the consumer polls. With POP3, only INBOX exists.")
    private String folderName = MailConstants.MAIL_DEFAULT_FOLDER;
    @UriParam(description = "Whether the consumer deletes a mail once its exchange completed successfully: it sets the"
                            + " DELETED flag on the mail instead of the SEEN flag, and the mail is removed from the server"
                            + " when the folder is closed (see closeFolder). The CamelMailDelete header overrides this"
                            + " option for a mail. POP3 keeps no SEEN flag on the server, so with POP3 deleting is how a"
                            + " consumed mail is not consumed again.")
    @Metadata(label = "consumer")
    private boolean delete;
    @UriParam(description = "The IMAP folder to copy a mail to once its exchange completed successfully. The folder is"
                            + " created if it does not exist. The CamelMailCopyTo header overrides this option for a mail."
                            + " Ignored for POP3.")
    @Metadata(label = "consumer")
    private String copyTo;
    @UriParam(description = "The IMAP folder to move a mail to once its exchange completed successfully: the mail is"
                            + " copied to that folder and flagged DELETED in the polled folder, from which it is removed"
                            + " when the folder is closed (see closeFolder). The folder is created if it does not exist."
                            + " The CamelMailMoveTo header overrides this option for a mail. Ignored for POP3.")
    @Metadata(label = "consumer")
    private String moveTo;
    @UriParam(defaultValue = "true",
              description = "Whether the consumer polls only the mails that do not have the SEEN flag. Ignored when a"
                            + " searchTerm is set. POP3 keeps no flags on the server, so every mail counts as unseen each"
                            + " time the folder is opened: use delete=true, or an idempotentRepository with"
                            + " idempotentRepositoryRemoveOnCommit=false, to not consume a mail again.")
    @Metadata(label = "consumer")
    private boolean unseen = true;
    @UriParam(label = "advanced",
              description = "Whether to ignore the scheme of the endpoint URI when configuring the mail protocol. "
                            + "By default the scheme (imap, imaps, pop3, pop3s, smtp or smtps) sets the protocol used "
                            + "to talk to the mail server. Enable this to keep a protocol that was already configured "
                            + "on the mail configuration, for example one shared via the component.")
    private boolean ignoreUriScheme;
    @UriParam(description = "The Reply-To addresses of the mails the producer sends, separated by comma or semicolon."
                            + " The Reply-To header of the message is ignored unless useHeaderReplyTo=true.")
    @Metadata(label = "producer")
    private String replyTo;
    @UriParam(defaultValue = "-1",
              description = "The maximum number of mails the consumer consumes per poll, which avoids loading the mail"
                            + " server when a folder holds many mails. -1 (default) sets no limit here, so"
                            + " maxMessagesPerPoll applies. 0 skips every poll, so no mail is consumed. A value of 0 or"
                            + " more takes precedence over maxMessagesPerPoll.")
    @Metadata(label = "consumer,advanced")
    private int fetchSize = -1;
    @UriParam(label = "advanced",
              description = "Whether to turn on the debug output of Jakarta Mail (Session.setDebug), which prints the"
                            + " protocol commands and responses to System.out. Not applied when a session is set."
                            + " For TLS/SSL debug output, enable it at the JVM level with -Djavax.net.debug=ssl (or all)"
                            + " on the command line instead.")
    private boolean debugMode;
    @UriParam(defaultValue = "" + MailConstants.MAIL_DEFAULT_CONNECTION_TIMEOUT, label = "advanced",
              description = "The timeout in milliseconds for connecting to the mail server and for reading from the"
                            + " connection: Camel sets it as the connectiontimeout and timeout properties of the protocol"
                            + " in the Jakarta Mail session (for example mail.imaps.connectiontimeout and"
                            + " mail.imaps.timeout). 0 or a negative value means no timeout. Not applied when"
                            + " javaMailProperties or session is set.")
    private int connectionTimeout = MailConstants.MAIL_DEFAULT_CONNECTION_TIMEOUT;
    @UriParam(defaultValue = "" + MailConstants.MAIL_DEFAULT_MAX_MULTIPART_DEPTH, label = "advanced",
              description = "The maximum nesting depth of multipart MIME parts the consumer descends into when "
                            + "extracting attachments. A message nested deeper than this has its deeper parts "
                            + "skipped, so a crafted deeply nested multipart cannot exhaust the stack. Increase it "
                            + "only if a legitimate source produces unusually deep nesting.")
    private int maxMultipartDepth = MailConstants.MAIL_DEFAULT_MAX_MULTIPART_DEPTH;
    @UriParam(defaultValue = "text/plain", label = "advanced",
              description = "The Content-Type of the mail body the producer sends, for example text/html for an HTML"
                            + " mail. The contentType or Content-Type header of the message overrides it. When a text type"
                            + " has no charset, the charset of the exchange, else the default charset of Jakarta Mail, is"
                            + " added.")
    private String contentType = "text/plain";
    @UriParam(defaultValue = MailConstants.MAIL_ALTERNATIVE_BODY, label = "advanced",
              description = "The name of the message header that holds the plain text alternative of the body. When the"
                            + " message has this header, the producer sends a multipart/alternative mail with that text"
                            + " and the body (in contentType, typically text/html) as its two parts, and removes the"
                            + " header.")
    private String alternativeBodyHeader = MailConstants.MAIL_ALTERNATIVE_BODY;
    @UriParam(label = "advanced",
              description = "Whether the producer adds the attachments of the message with the Content-Disposition"
                            + " inline instead of attachment. With an alternative body (see alternativeBodyHeader), the"
                            + " inline attachments go with the body into a multipart/related part, so an HTML body can"
                            + " refer to them by Content-ID: an attachment whose name starts with cid: gets the rest of"
                            + " the name as Content-ID.")
    private boolean useInlineAttachments;
    @UriParam(label = "advanced",
              description = "Whether the producer removes a charset that the JVM does not support from the Content-Type"
                            + " (logging a WARN) instead of failing to send the mail. A text body then gets the default"
                            + " charset of Jakarta Mail.")
    private boolean ignoreUnsupportedCharset;
    @UriParam(label = "producer,advanced,security", security = "insecure:ssl",
              description = "Whether to allow dynamic JavaMail session properties (message headers whose key starts "
                            + "with mail.smtp. or mail.smtps.) to override the endpoint configuration on a "
                            + "per-message basis. This is disabled by default. Only enable it when these headers "
                            + "originate exclusively from trusted route logic, never from data crossing a trust "
                            + "boundary (for example HTTP query parameters, or JMS/Kafka messages from untrusted "
                            + "producers). When enabled, an attacker able to set these headers could weaken transport "
                            + "security (such as mail.smtp.ssl.trust or mail.smtp.starttls.enable) or redirect the "
                            + "SMTP connection.")
    private boolean useJavaMailSessionPropertiesFromHeaders;
    @UriParam(label = "producer",
              description = "Whether the To, Cc and Bcc headers of the message set the recipients of the mail. When"
                            + " true and the message has any of these headers, the mail goes only to the addresses in"
                            + " the headers, and the to, cc and bcc options are ignored. When false (default), these"
                            + " headers are ignored and not copied into the mail.")
    private boolean useHeaderRecipients;
    @UriParam(label = "producer",
              description = "Whether the From and Sender headers of the message set the From and Sender of the mail,"
                            + " overriding the from option. When false (default), both headers are ignored.")
    private boolean useHeaderFrom;
    @UriParam(label = "producer",
              description = "Whether the Subject header of the message sets the subject of the mail, overriding the"
                            + " subject option. When false (default), the header is ignored.")
    private boolean useHeaderSubject;
    @UriParam(label = "producer",
              description = "Whether the Reply-To header of the message sets the Reply-To of the mail, overriding the"
                            + " replyTo option. When false (default), the header is ignored.")
    private boolean useHeaderReplyTo;
    @UriParam(description = "Whether the consumer closes the folder and disconnects from the mail server (Store.close)"
                            + " after each poll, so that every poll connects again. By default the connection stays open"
                            + " between polls.")
    @Metadata(label = "consumer")
    private boolean disconnect;
    @UriParam(defaultValue = "true",
              description = "Whether the consumer closes the folder after each poll. Closing expunges the mails flagged"
                            + " DELETED (by delete or moveTo). With closeFolder=false and disconnect=false the folder stays"
                            + " open between polls, and deleted mails are removed only when the folder is closed, at the"
                            + " latest when the consumer stops. Keep it true for POP3: a POP3 folder that stays open does"
                            + " not see new mails.")
    @Metadata(label = "consumer")
    private boolean closeFolder = true;
    @UriParam(defaultValue = "true",
              description = "Whether the consumer sets peek on each IMAP mail (IMAPMessage.setPeek) before reading it, so"
                            + " reading the mail does not set the SEEN flag on the server. The consumer then sets SEEN (or"
                            + " DELETED) only once the exchange completed successfully, so a mail whose exchange failed"
                            + " stays unseen and a later poll consumes it again. With peek=false the server sets SEEN when"
                            + " the content is read, which with mapMailMessage=true happens for every mail of a poll when"
                            + " it is retrieved: a mail that fails or is not routed (the consumer stops, or an earlier mail"
                            + " of the poll failed) is then not polled again with unseen=true. IMAP only.")
    @Metadata(label = "consumer")
    private boolean peek = true;
    @UriParam(description = "Whether the consumer skips a mail that it cannot retrieve or map to an exchange (for"
                            + " example a malformed mail), logging it at DEBUG, and goes on with the next mail. When"
                            + " neither this option nor handleFailedMessage is set, the poll fails and none of its mails is"
                            + " routed. Takes precedence over handleFailedMessage."
                            + " When an idempotentRepository is configured, a mail that fails is retried on the next poll.")
    @Metadata(label = "consumer")
    private boolean skipFailedMessage;
    @UriParam(description = "Whether the consumer passes the exception of a mail that it cannot retrieve or map to an"
                            + " exchange to its exception handler (which logs it at WARN, or with bridgeErrorHandler=true"
                            + " routes it to the error handler of the route), and goes on with the next mail. When neither"
                            + " this option nor skipFailedMessage is set, the poll fails and none of its mails is routed."
                            + " When an idempotentRepository is configured, a mail that fails is retried on the next poll.")
    @Metadata(label = "consumer")
    private boolean handleFailedMessage;
    @UriParam(defaultValue = "false",
              description = "Whether the consumer unfolds the mail header values and decodes their MIME encoded words"
                            + " (MimeUtility.decodeText, for example =?UTF-8?B?...?=) before it maps them to Camel"
                            + " headers.")
    @Metadata(label = "consumer")
    private boolean mimeDecodeHeaders;
    @UriParam(label = "consumer",
              description = "Whether the consumer decodes MIME encoded file names of attachments with"
                            + " MimeUtility.decodeText. This is like setting the system property"
                            + " mail.mime.decodefilename=true.")
    private boolean decodeFilename;
    @UriParam(label = "security",
              description = "The SSL/TLS configuration (key store, trust store, protocols) of the connection to the mail"
                            + " server. Used for imaps, pop3s and smtps, and for imap, pop3 and smtp when STARTTLS is"
                            + " turned on in additionalJavaMailProperties, for example with mail.smtp.starttls.enable=true"
                            + " or mail.smtp.starttls.required=true (mail.imap. or mail.pop3. for the others). Not applied when"
                            + " javaMailProperties or session is set. Without it, the default SSL socket factory of the"
                            + " JVM is used.")
    private SSLContextParameters sslContextParameters;
    @UriParam(label = "advanced", prefix = "mail.", multiValue = true,
              description = "Jakarta Mail session properties to add to the ones Camel sets from the other options,"
                            + " replacing them on the same key, for example mail.smtp.starttls.enable=true. In the"
                            + " endpoint URI, each option whose name starts with mail. is such a property. Ignored when"
                            + " javaMailProperties or session is set.")
    private Properties additionalJavaMailProperties;
    @UriParam(label = "advanced",
              description = "A resolver that sets the Content-Transfer-Encoding (for example base64) of each attachment"
                            + " the producer adds. When it returns null, Jakarta Mail chooses the encoding.")
    private AttachmentsContentTransferEncodingResolver attachmentsContentTransferEncodingResolver;
    @UriParam(label = "advanced",
              description = "The Jakarta Mail session properties to use instead of the ones Camel creates: Camel then"
                            + " adds neither the JVM system properties nor the properties it sets from the other options"
                            + " (host, port, auth, connectionTimeout, sslContextParameters), and ignores"
                            + " additionalJavaMailProperties. Not applied when session is set.")
    private Properties javaMailProperties;
    @UriParam(label = "advanced",
              description = "A MailAuthenticator (a jakarta.mail.Authenticator) that supplies the user name and password"
                            + " each time Camel connects, instead of the username and password options. Use it for"
                            + " credentials that change, such as OAuth2 access tokens that expire.")
    private MailAuthenticator authenticator;
    @UriParam(label = "consumer,advanced",
              description = "Whether to fail processing the mail if the mail message contains attachments with "
                            + "duplicate file names. If set to false, then the duplicate attachment is skipped and a "
                            + "WARN is logged. If set to true, then an exception is thrown failing to process the "
                            + "mail message.")
    private boolean failOnDuplicateFileAttachment;
    @UriParam(label = "consumer,advanced",
              description = "How the consumer names an attachment (a part with the Content-Disposition attachment or"
                            + " inline) that has no file name: never (default) leaves it without a name, so it is not"
                            + " extracted as an attachment; uuid names it with a random UUID.")
    private String generateMissingAttachmentNames = MAIL_GENERATE_MISSING_ATTACHMENT_NAMES_NEVER;
    @UriParam(label = "consumer,advanced",
              description = "How the consumer handles attachments of a mail that have the same file name: never"
                            + " (default) keeps the first one and skips the others, or fails with"
                            + " failOnDuplicateFileAttachment=true; uuidPrefix renames them to uuid_filename.ext; uuidSuffix"
                            + " renames them to filename_uuid.ext.")
    private String handleDuplicateAttachmentNames = MAIL_HANDLE_DUPLICATE_ATTACHMENT_NAMES_NEVER;

    public MailConfiguration() {
    }

    public MailConfiguration(CamelContext context) {
        this.applicationClassLoader = context.getApplicationContextClassLoader();
    }

    /**
     * Returns a copy of this configuration
     */
    public MailConfiguration copy() {
        try {
            MailConfiguration copy = (MailConfiguration) clone();
            // must set a new recipients map as clone reuse the same reference
            copy.recipients = new HashMap<>();
            copy.recipients.putAll(this.recipients);
            return copy;
        } catch (CloneNotSupportedException e) {
            throw new RuntimeCamelException(e);
        }
    }

    public void configure(URI uri) {
        String value = uri.getHost();
        if (value != null) {
            setHost(value);
        }

        if (!isIgnoreUriScheme()) {
            String scheme = uri.getScheme();
            if (scheme != null) {
                configureProtocol(scheme);
            }
        }

        String userInfo = uri.getUserInfo();
        if (userInfo != null) {
            String[] parts = uri.getUserInfo().split(":");
            if (parts.length == 2) {
                setUsername(parts[0]);
                setPassword(parts[1]);
            } else {
                setUsername(userInfo);
            }
        }

        int uriPort = uri.getPort();
        if (uriPort > 0) {
            setPort(uriPort);
        } else if (this.port <= 0) {
            // resolve the default port if no port number was provided, and not already configured with a port number
            setPort(MailUtils.getDefaultPortForProtocol(uri.getScheme()));
        }
    }

    protected JavaMailSender createJavaMailSender(CamelContext context) {
        return new DefaultJavaMailSender();
    }

    protected void configureJavaMailSender(CamelContext context, JavaMailSender answer) {
        if (answer.getJavaMailProperties() == null || answer.getJavaMailProperties().isEmpty()) {
            if (javaMailProperties != null) {
                // use a copy so that per-sender adjustments (such as the per-message properties a producer
                // derives from message headers) stay local to the sender and do not mutate the shared
                // endpoint properties observed by the default sender and other senders
                answer.setJavaMailProperties((Properties) javaMailProperties.clone());
            } else {
                // set default properties if none provided
                answer.setJavaMailProperties(createJavaMailProperties(context));
                // add additional properties if provided
                if (additionalJavaMailProperties != null) {
                    answer.getJavaMailProperties().putAll(additionalJavaMailProperties);
                }
            }
        }

        if (answer.getHost() == null && host != null) {
            answer.setHost(host);
        }
        if (answer.getPort() <= 0 && port >= 0) {
            answer.setPort(port);
        }
        if (answer.getUsername() == null && username != null) {
            answer.setUsername(username);
        }
        if (answer.getPassword() == null && password != null) {
            answer.setPassword(password);
        }
        if (answer.getAuthenticator() == null && authenticator != null) {
            answer.setAuthenticator(authenticator);
        }
        if (answer.getProtocol() == null && protocol != null) {
            answer.setProtocol(protocol);
        }
        if (answer.getSession() == null) {
            if (session != null) {
                answer.setSession(session);
                String hostPropertyValue = session.getProperty("mail.smtp.host");
                if (hostPropertyValue == null || hostPropertyValue.isEmpty()) {
                    hostPropertyValue = session.getProperty("mail.smtps.host");
                }
                if (hostPropertyValue != null && !hostPropertyValue.isEmpty()) {
                    answer.setHost(hostPropertyValue);
                }
                String portPropertyValue = session.getProperty("mail.smtp.port");
                if (portPropertyValue == null || portPropertyValue.isEmpty()) {
                    portPropertyValue = session.getProperty("mail.smtps.port");
                }
                if (portPropertyValue != null && !portPropertyValue.isEmpty()) {
                    answer.setPort(Integer.parseInt(portPropertyValue));
                }
            } else {
                ClassLoader tccl = Thread.currentThread().getContextClassLoader();
                try {
                    if (applicationClassLoader != null) {
                        Thread.currentThread().setContextClassLoader(applicationClassLoader);
                    }
                    // use our authenticator that does not live user interaction but returns the already configured username and password
                    Session sessionInstance = Session.getInstance(answer.getJavaMailProperties(),
                            authenticator == null
                                    ? new DefaultAuthenticator(answer.getUsername(), answer.getPassword()) : authenticator);
                    // sets the debug mode of the underlying mail framework
                    sessionInstance.setDebug(debugMode);
                    answer.setSession(sessionInstance);
                } finally {
                    Thread.currentThread().setContextClassLoader(tccl);
                }
            }
        }
    }

    private Properties createJavaMailProperties(CamelContext context) {
        // clone the system properties and set the java mail properties
        Properties properties = (Properties) System.getProperties().clone();
        properties.put("mail." + protocol + ".connectiontimeout", connectionTimeout);
        properties.put("mail." + protocol + ".timeout", connectionTimeout);
        properties.put("mail." + protocol + ".host", host);
        properties.put("mail." + protocol + ".port", Integer.toString(port));
        String pUserName = getPasswordAuthentication().getUserName();
        if (pUserName != null) {
            properties.put("mail." + protocol + ".user", pUserName);
            properties.put("mail.user", pUserName);
            properties.put("mail." + protocol + ".auth", "true");
        } else {
            properties.put("mail." + protocol + ".auth", "false");
        }
        properties.put("mail.transport.protocol", protocol);
        properties.put("mail.store.protocol", protocol);
        properties.put("mail.host", host);

        if (sslContextParameters != null && isSecureProtocol()) {
            properties.put("mail." + protocol + ".socketFactory", createSSLContext(context).getSocketFactory());
            properties.put("mail." + protocol + ".socketFactory.fallback", "false");
            properties.put("mail." + protocol + ".socketFactory.port", Integer.toString(port));
        }
        if (sslContextParameters != null && isStartTlsEnabled()) {
            properties.put("mail." + protocol + ".ssl.socketFactory", createSSLContext(context).getSocketFactory());
            properties.put("mail." + protocol + ".ssl.socketFactory.port", Integer.toString(port));
        }

        return properties;
    }

    /**
     * Returns the password authentication from the authenticator or from the parameters user and password.
     */
    public PasswordAuthentication getPasswordAuthentication() {
        // call authenticator so that the authenticator can dynamically determine the password or token
        return authenticator == null
                ? new PasswordAuthentication(username, password) : authenticator.getPasswordAuthentication();
    }

    private SSLContext createSSLContext(CamelContext context) {
        try {
            return sslContextParameters.createSSLContext(context);
        } catch (Exception e) {
            throw new RuntimeCamelException("Error initializing SSLContext.", e);
        }
    }

    /**
     * Is the used protocol to be secure or not
     */
    public boolean isSecureProtocol() {
        return this.protocol.equalsIgnoreCase("smtps") || this.protocol.equalsIgnoreCase("pop3s")
                || this.protocol.equalsIgnoreCase("imaps");
    }

    public boolean isStartTlsEnabled() {
        if (additionalJavaMailProperties != null) {
            return ObjectHelper.equal(additionalJavaMailProperties.getProperty("mail." + protocol + ".starttls.enable"), "true",
                    true)
                    || ObjectHelper.equal(additionalJavaMailProperties.getProperty("mail." + protocol + ".starttls.required"),
                            "true", true);
        }

        return false;
    }

    public String getMailStoreLogInformation() {
        String ssl = "";
        if (isSecureProtocol()) {
            ssl = " (SSL enabled)";
        }

        return protocol + "://" + host + ":" + port + ssl + ", folder=" + folderName;
    }

    // Properties
    // -------------------------------------------------------------------------

    public JavaMailSender getJavaMailSender() {
        return javaMailSender;
    }

    /**
     * A custom JavaMailSender that the producer sends the mails with. Camel sets the host, port, username, password,
     * authenticator, protocol and Jakarta Mail session on it where it has none. The default DefaultJavaMailSender
     * connects a Transport for each mail it sends. The consumer does not use it.
     */
    public void setJavaMailSender(JavaMailSender javaMailSender) {
        this.javaMailSender = javaMailSender;
    }

    public String getHost() {
        return host;
    }

    /**
     * The mail server host name
     */
    public void setHost(String host) {
        this.host = host;
    }

    public Properties getJavaMailProperties() {
        return javaMailProperties;
    }

    /**
     * The Jakarta Mail session properties to use instead of the ones Camel creates: Camel then adds neither the JVM
     * system properties nor the properties it sets from the other options (host, port, auth, connectionTimeout,
     * sslContextParameters), and ignores additionalJavaMailProperties. Not applied when session is set.
     */
    public void setJavaMailProperties(Properties javaMailProperties) {
        this.javaMailProperties = javaMailProperties;
    }

    public Properties getAdditionalJavaMailProperties() {
        if (additionalJavaMailProperties == null) {
            additionalJavaMailProperties = new Properties();
        }
        return additionalJavaMailProperties;
    }

    /**
     * Jakarta Mail session properties to add to the ones Camel sets from the other options, replacing them on the same
     * key, for example mail.smtp.starttls.enable=true. In the endpoint URI, each option whose name starts with mail. is
     * such a property. Ignored when javaMailProperties or session is set.
     */
    public void setAdditionalJavaMailProperties(Properties additionalJavaMailProperties) {
        this.additionalJavaMailProperties = additionalJavaMailProperties;
    }

    public String getPassword() {
        return password;
    }

    /**
     * The password to log in to the mail server. Ignored when an authenticator is set.
     */
    public void setPassword(String password) {
        this.password = password;
    }

    public MailAuthenticator getAuthenticator() {
        return authenticator;
    }

    /**
     * A MailAuthenticator (a jakarta.mail.Authenticator) that supplies the user name and password each time Camel
     * connects, instead of the username and password options. Use it for credentials that change, such as OAuth2 access
     * tokens that expire.
     */
    public void setAuthenticator(MailAuthenticator authenticator) {
        this.authenticator = authenticator;
    }

    public String getSubject() {
        return subject;
    }

    /**
     * The Subject of the message being sent. The Subject message header is ignored unless useHeaderSubject=true, in
     * which case it overrides this option.
     */
    public void setSubject(String subject) {
        this.subject = subject;
    }

    public int getPort() {
        return port;
    }

    /**
     * The port of the mail server. When not set, the default port of the protocol is used: 25 for smtp, 465 for smtps,
     * 110 for pop3, 995 for pop3s, 143 for imap and 993 for imaps.
     */
    public void setPort(int port) {
        this.port = port;
    }

    public String getProtocol() {
        return protocol;
    }

    /**
     * The protocol for communicating with the mail server
     */
    public void configureProtocol(String protocol) {
        this.protocol = protocol;
    }

    public Session getSession() {
        return session;
    }

    /**
     * A jakarta.mail.Session to use instead of the one Camel creates, for example a session managed by an application
     * server. Camel then does not apply javaMailProperties, additionalJavaMailProperties, connectionTimeout,
     * sslContextParameters and debugMode, and the producer takes the host and port from the mail.smtp.host (or
     * mail.smtps.host) and mail.smtp.port (or mail.smtps.port) properties of the session when they are set. The
     * username and password options are still used to connect.
     */
    public void setSession(Session session) {
        this.session = session;
    }

    public String getUsername() {
        return username;
    }

    /**
     * The user name to log in to the mail server. It is not used for the login when an authenticator is set. For the
     * producer, when no to, cc or bcc recipient is configured, it also defaults the to option to this user name, adding
     * an at sign and the host when the user name has no at sign. The default is applied lazily when the endpoint is
     * created.
     */
    public void setUsername(String username) {
        this.username = username;
    }

    /**
     * Applies the username-derived To default lazily when no to, cc or bcc recipient has been configured. Called by
     * {@link MailComponent} in its {@code createEndpoint} method, after all URI options are bound and the host is
     * known, so that component-level username settings (applied before the host is set) do not produce a bogus
     * {@code user@null} address, and so that a bcc-only or cc-only producer does not silently acquire an unwanted To
     * recipient.
     */
    void applyUsernameToDefault() {
        if (username == null || !getRecipients().isEmpty()) {
            return;
        }
        // set default destination to username@host for backwards compatibility
        String address = username;
        if (address.indexOf('@') == -1) {
            address += "@" + host;
        }
        setTo(address);
    }

    public String getFrom() {
        return from;
    }

    /**
     * The From address of the mails the producer sends. The From header of the message is ignored unless
     * useHeaderFrom=true.
     */
    public void setFrom(String from) {
        this.from = from;
    }

    public boolean isDelete() {
        return delete;
    }

    /**
     * Whether the consumer deletes a mail once its exchange completed successfully: it sets the DELETED flag on the
     * mail instead of the SEEN flag, and the mail is removed from the server when the folder is closed (see
     * closeFolder). The CamelMailDelete header overrides this option for a mail. POP3 keeps no SEEN flag on the server,
     * so with POP3 deleting is how a consumed mail is not consumed again.
     */
    public void setDelete(boolean delete) {
        this.delete = delete;
    }

    public boolean isMapMailMessage() {
        return mapMailMessage;
    }

    /**
     * Whether the consumer maps the mail to the Camel message: the content of the mail becomes the body (a String for a
     * text mail, a Multipart for a multipart mail) and the attachments become Camel attachments, all read from the
     * server when the mail is polled. When false, the body is the jakarta.mail.Message itself, no attachments are
     * extracted, and the content is read only when the route reads it. In both cases the mail headers become Camel
     * headers.
     */
    public void setMapMailMessage(boolean mapMailMessage) {
        this.mapMailMessage = mapMailMessage;
    }

    public String getFolderName() {
        return folderName;
    }

    /**
     * The name of the folder the consumer polls. With POP3, only INBOX exists.
     */
    public void setFolderName(String folderName) {
        this.folderName = folderName;
    }

    public boolean isIgnoreUriScheme() {
        return ignoreUriScheme;
    }

    /**
     * Whether to ignore the scheme of the endpoint URI when configuring the mail protocol. By default the scheme (imap,
     * imaps, pop3, pop3s, smtp or smtps) sets the protocol used to talk to the mail server. Enable this to keep a
     * protocol that was already configured on the mail configuration, for example one shared via the component.
     */
    public void setIgnoreUriScheme(boolean ignoreUriScheme) {
        this.ignoreUriScheme = ignoreUriScheme;
    }

    public boolean isUnseen() {
        return unseen;
    }

    /**
     * Whether the consumer polls only the mails that do not have the SEEN flag. Ignored when a searchTerm is set. POP3
     * keeps no flags on the server, so every mail counts as unseen each time the folder is opened: use delete=true, or
     * an idempotentRepository with idempotentRepositoryRemoveOnCommit=false, to not consume a mail again.
     */
    public void setUnseen(boolean unseen) {
        this.unseen = unseen;
    }

    /**
     * The To recipients of the mails the producer sends, separated by comma or semicolon. Ignored when
     * useHeaderRecipients=true and the message has a To, Cc or Bcc header.
     */
    public void setTo(String address) {
        this.to = address;
        recipients.put(Message.RecipientType.TO, address);
    }

    public String getTo() {
        return to;
    }

    /**
     * The Cc recipients of the mails the producer sends, separated by comma or semicolon. Ignored when
     * useHeaderRecipients=true and the message has a To, Cc or Bcc header.
     */
    public void setCc(String address) {
        this.cc = address;
        recipients.put(Message.RecipientType.CC, address);
    }

    public String getCc() {
        return cc;
    }

    /**
     * The Bcc recipients of the mails the producer sends, separated by comma or semicolon. Ignored when
     * useHeaderRecipients=true and the message has a To, Cc or Bcc header.
     */
    public void setBcc(String address) {
        this.bcc = address;
        recipients.put(Message.RecipientType.BCC, address);
    }

    public String getBcc() {
        return bcc;
    }

    public Map<Message.RecipientType, String> getRecipients() {
        return recipients;
    }

    public String getReplyTo() {
        return replyTo;
    }

    /**
     * The Reply-To addresses of the mails the producer sends, separated by comma or semicolon. The Reply-To header of
     * the message is ignored unless useHeaderReplyTo=true.
     */
    public void setReplyTo(String replyTo) {
        this.replyTo = replyTo;
    }

    public int getFetchSize() {
        return fetchSize;
    }

    /**
     * The maximum number of mails the consumer consumes per poll, which avoids loading the mail server when a folder
     * holds many mails. -1 (default) sets no limit here, so maxMessagesPerPoll applies. 0 skips every poll, so no mail
     * is consumed. A value of 0 or more takes precedence over maxMessagesPerPoll.
     */
    public void setFetchSize(int fetchSize) {
        this.fetchSize = fetchSize;
    }

    public boolean isDebugMode() {
        return debugMode;
    }

    /**
     * Whether to turn on the debug output of Jakarta Mail (Session.setDebug), which prints the protocol commands and
     * responses to System.out. Not applied when a session is set. For TLS/SSL debug output, enable it at the JVM level
     * with -Djavax.net.debug=ssl (or all) on the command line instead.
     */
    public void setDebugMode(boolean debugMode) {
        this.debugMode = debugMode;
    }

    public long getConnectionTimeout() {
        return connectionTimeout;
    }

    /**
     * The timeout in milliseconds for connecting to the mail server and for reading from the connection: Camel sets it
     * as the connectiontimeout and timeout properties of the protocol in the Jakarta Mail session (for example
     * mail.imaps.connectiontimeout and mail.imaps.timeout). 0 or a negative value means no timeout. Not applied when
     * javaMailProperties or session is set.
     */
    public void setConnectionTimeout(int connectionTimeout) {
        this.connectionTimeout = connectionTimeout;
    }

    public int getMaxMultipartDepth() {
        return maxMultipartDepth;
    }

    /**
     * The maximum nesting depth of multipart MIME parts the consumer descends into when extracting attachments. A
     * message nested deeper than this has its deeper parts skipped, so a crafted deeply nested multipart cannot exhaust
     * the stack. Increase it only if a legitimate source produces unusually deep nesting.
     */
    public void setMaxMultipartDepth(int maxMultipartDepth) {
        this.maxMultipartDepth = maxMultipartDepth;
    }

    public String getContentType() {
        return contentType;
    }

    /**
     * The Content-Type of the mail body the producer sends, for example text/html for an HTML mail. The contentType or
     * Content-Type header of the message overrides it. When a text type has no charset, the charset of the exchange,
     * else the default charset of Jakarta Mail, is added.
     */
    public void setContentType(String contentType) {
        this.contentType = contentType;
    }

    public String getAlternativeBodyHeader() {
        return alternativeBodyHeader;
    }

    /**
     * The name of the message header that holds the plain text alternative of the body. When the message has this
     * header, the producer sends a multipart/alternative mail with that text and the body (in contentType, typically
     * text/html) as its two parts, and removes the header.
     */
    public void setAlternativeBodyHeader(String alternativeBodyHeader) {
        this.alternativeBodyHeader = alternativeBodyHeader;
    }

    public boolean isUseInlineAttachments() {
        return useInlineAttachments;
    }

    /**
     * Whether the producer adds the attachments of the message with the Content-Disposition inline instead of
     * attachment. With an alternative body (see alternativeBodyHeader), the inline attachments go with the body into a
     * multipart/related part, so an HTML body can refer to them by Content-ID: an attachment whose name starts with
     * cid: gets the rest of the name as Content-ID.
     */
    public void setUseInlineAttachments(boolean useInlineAttachments) {
        this.useInlineAttachments = useInlineAttachments;
    }

    public boolean isUseJavaMailSessionPropertiesFromHeaders() {
        return useJavaMailSessionPropertiesFromHeaders;
    }

    /**
     * Whether to allow dynamic JavaMail session properties (message headers whose key starts with mail.smtp. or
     * mail.smtps.) to override the endpoint configuration on a per-message basis. This is disabled by default. Only
     * enable it when these headers originate exclusively from trusted route logic, never from data crossing a trust
     * boundary (for example HTTP query parameters, or JMS/Kafka messages from untrusted producers). When enabled, an
     * attacker able to set these headers could weaken transport security (such as mail.smtp.ssl.trust or
     * mail.smtp.starttls.enable) or redirect the SMTP connection.
     */
    public void setUseJavaMailSessionPropertiesFromHeaders(boolean useJavaMailSessionPropertiesFromHeaders) {
        this.useJavaMailSessionPropertiesFromHeaders = useJavaMailSessionPropertiesFromHeaders;
    }

    public boolean isUseHeaderRecipients() {
        return useHeaderRecipients;
    }

    /**
     * Whether the To, Cc and Bcc headers of the message set the recipients of the mail. When true and the message has
     * any of these headers, the mail goes only to the addresses in the headers, and the to, cc and bcc options are
     * ignored. When false (default), these headers are ignored and not copied into the mail.
     */
    public void setUseHeaderRecipients(boolean useHeaderRecipients) {
        this.useHeaderRecipients = useHeaderRecipients;
    }

    public boolean isUseHeaderFrom() {
        return useHeaderFrom;
    }

    /**
     * Whether the From and Sender headers of the message set the From and Sender of the mail, overriding the from
     * option. When false (default), both headers are ignored.
     */
    public void setUseHeaderFrom(boolean useHeaderFrom) {
        this.useHeaderFrom = useHeaderFrom;
    }

    public boolean isUseHeaderSubject() {
        return useHeaderSubject;
    }

    /**
     * Whether the Subject header of the message sets the subject of the mail, overriding the subject option. When false
     * (default), the header is ignored.
     */
    public void setUseHeaderSubject(boolean useHeaderSubject) {
        this.useHeaderSubject = useHeaderSubject;
    }

    public boolean isUseHeaderReplyTo() {
        return useHeaderReplyTo;
    }

    /**
     * Whether the Reply-To header of the message sets the Reply-To of the mail, overriding the replyTo option. When
     * false (default), the header is ignored.
     */
    public void setUseHeaderReplyTo(boolean useHeaderReplyTo) {
        this.useHeaderReplyTo = useHeaderReplyTo;
    }

    public boolean isIgnoreUnsupportedCharset() {
        return ignoreUnsupportedCharset;
    }

    /**
     * Whether the producer removes a charset that the JVM does not support from the Content-Type (logging a WARN)
     * instead of failing to send the mail. A text body then gets the default charset of Jakarta Mail.
     */
    public void setIgnoreUnsupportedCharset(boolean ignoreUnsupportedCharset) {
        this.ignoreUnsupportedCharset = ignoreUnsupportedCharset;
    }

    public boolean isDisconnect() {
        return disconnect;
    }

    /**
     * Whether the consumer closes the folder and disconnects from the mail server (Store.close) after each poll, so
     * that every poll connects again. By default the connection stays open between polls.
     */
    public void setDisconnect(boolean disconnect) {
        this.disconnect = disconnect;
    }

    public boolean isCloseFolder() {
        return closeFolder;
    }

    /**
     * Whether the consumer closes the folder after each poll. Closing expunges the mails flagged DELETED (by delete or
     * moveTo). With closeFolder=false and disconnect=false the folder stays open between polls, and deleted mails are
     * removed only when the folder is closed, at the latest when the consumer stops. Keep it true for POP3: a POP3
     * folder that stays open does not see new mails.
     */
    public void setCloseFolder(boolean closeFolder) {
        this.closeFolder = closeFolder;
    }

    public SSLContextParameters getSslContextParameters() {
        return sslContextParameters;
    }

    /**
     * The SSL/TLS configuration (key store, trust store, protocols) of the connection to the mail server. Used for
     * imaps, pop3s and smtps, and for imap, pop3 and smtp when STARTTLS is turned on in additionalJavaMailProperties,
     * for example with mail.smtp.starttls.enable=true or mail.smtp.starttls.required=true (mail.imap. or mail.pop3. for
     * the others). Not applied when javaMailProperties or session is set. Without it, the default SSL socket factory of
     * the JVM is used.
     */
    public void setSslContextParameters(SSLContextParameters sslContextParameters) {
        this.sslContextParameters = sslContextParameters;
    }

    public String getCopyTo() {
        return copyTo;
    }

    public String getMoveTo() {
        return moveTo;
    }

    /**
     * The IMAP folder to move a mail to once its exchange completed successfully: the mail is copied to that folder and
     * flagged DELETED in the polled folder, from which it is removed when the folder is closed (see closeFolder). The
     * folder is created if it does not exist. The CamelMailMoveTo header overrides this option for a mail. Ignored for
     * POP3.
     */
    public void setMoveTo(String moveTo) {
        this.moveTo = moveTo;
    }

    /**
     * The IMAP folder to copy a mail to once its exchange completed successfully. The folder is created if it does not
     * exist. The CamelMailCopyTo header overrides this option for a mail. Ignored for POP3.
     */
    public void setCopyTo(String copyTo) {
        this.copyTo = copyTo;
    }

    public boolean isPeek() {
        return peek;
    }

    /**
     * Whether the consumer sets peek on each IMAP mail (IMAPMessage.setPeek) before reading it, so reading the mail
     * does not set the SEEN flag on the server. The consumer then sets SEEN (or DELETED) only once the exchange
     * completed successfully, so a mail whose exchange failed stays unseen and a later poll consumes it again. With
     * peek=false the server sets SEEN when the content is read, which with mapMailMessage=true happens for every mail
     * of a poll when it is retrieved: a mail that fails or is not routed (the consumer stops, or an earlier mail of the
     * poll failed) is then not polled again with unseen=true. IMAP only.
     */
    public void setPeek(boolean peek) {
        this.peek = peek;
    }

    public boolean isSkipFailedMessage() {
        return skipFailedMessage;
    }

    /**
     * Whether the consumer skips a mail that it cannot retrieve or map to an exchange (for example a malformed mail),
     * logging it at DEBUG, and goes on with the next mail. When neither this option nor handleFailedMessage is set, the
     * poll fails and none of its mails is routed. Takes precedence over handleFailedMessage. When an
     * idempotentRepository is configured, a mail that fails is retried on the next poll.
     */
    public void setSkipFailedMessage(boolean skipFailedMessage) {
        this.skipFailedMessage = skipFailedMessage;
    }

    public boolean isHandleFailedMessage() {
        return handleFailedMessage;
    }

    /**
     * Whether the consumer passes the exception of a mail that it cannot retrieve or map to an exchange to its
     * exception handler (which logs it at WARN, or with bridgeErrorHandler=true routes it to the error handler of the
     * route), and goes on with the next mail. When neither this option nor skipFailedMessage is set, the poll fails and
     * none of its mails is routed. When an idempotentRepository is configured, a mail that fails is retried on the next
     * poll.
     */
    public void setHandleFailedMessage(boolean handleFailedMessage) {
        this.handleFailedMessage = handleFailedMessage;
    }

    public AttachmentsContentTransferEncodingResolver getAttachmentsContentTransferEncodingResolver() {
        return attachmentsContentTransferEncodingResolver;
    }

    /**
     * A resolver that sets the Content-Transfer-Encoding (for example base64) of each attachment the producer adds.
     * When it returns null, Jakarta Mail chooses the encoding.
     */
    public void setAttachmentsContentTransferEncodingResolver(
            AttachmentsContentTransferEncodingResolver attachmentsContentTransferEncodingResolver) {
        this.attachmentsContentTransferEncodingResolver = attachmentsContentTransferEncodingResolver;
    }

    /**
     * Whether the consumer unfolds the mail header values and decodes their MIME encoded words (MimeUtility.decodeText,
     * for example =?UTF-8?B?...?=) before it maps them to Camel headers.
     */
    public void setMimeDecodeHeaders(boolean mimeDecodeHeaders) {
        this.mimeDecodeHeaders = mimeDecodeHeaders;
    }

    public boolean isMimeDecodeHeaders() {
        return mimeDecodeHeaders;
    }

    public boolean isDecodeFilename() {
        return decodeFilename;
    }

    /**
     * Whether the consumer decodes MIME encoded file names of attachments with MimeUtility.decodeText. This is like
     * setting the system property mail.mime.decodefilename=true.
     */
    public void setDecodeFilename(boolean decodeFilename) {
        this.decodeFilename = decodeFilename;
    }

    public boolean isFailOnDuplicateFileAttachment() {
        return failOnDuplicateFileAttachment;
    }

    /**
     * Whether to fail processing the mail if the mail message contains attachments with duplicate file names. If set to
     * false, then the duplicate attachment is skipped and a WARN is logged. If set to true, then an exception is thrown
     * failing to process the mail message.
     */
    public void setFailOnDuplicateFileAttachment(boolean failOnDuplicateFileAttachment) {
        this.failOnDuplicateFileAttachment = failOnDuplicateFileAttachment;
    }

    public String getGenerateMissingAttachmentNames() {
        return generateMissingAttachmentNames;
    }

    /**
     * How the consumer names an attachment (a part with the Content-Disposition attachment or inline) that has no file
     * name: never (default) leaves it without a name, so it is not extracted as an attachment; uuid names it with a
     * random UUID.
     */
    public void setGenerateMissingAttachmentNames(String generateMissingAttachmentNames) {
        this.generateMissingAttachmentNames = generateMissingAttachmentNames;
    }

    public String getHandleDuplicateAttachmentNames() {
        return handleDuplicateAttachmentNames;
    }

    /**
     * How the consumer handles attachments of a mail that have the same file name: never (default) keeps the first one
     * and skips the others, or fails with failOnDuplicateFileAttachment=true; uuidPrefix renames them to
     * uuid_filename.ext; uuidSuffix renames them to filename_uuid.ext.
     */
    public void setHandleDuplicateAttachmentNames(String handleDuplicateAttachmentNames) {
        this.handleDuplicateAttachmentNames = handleDuplicateAttachmentNames;
    }
}
