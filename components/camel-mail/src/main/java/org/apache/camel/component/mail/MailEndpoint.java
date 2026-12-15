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

import java.util.Map;

import jakarta.mail.Message;
import jakarta.mail.search.SearchTerm;

import org.apache.camel.Category;
import org.apache.camel.Consumer;
import org.apache.camel.Exchange;
import org.apache.camel.Processor;
import org.apache.camel.Producer;
import org.apache.camel.spi.BodyType;
import org.apache.camel.spi.BodyType.Carrier;
import org.apache.camel.spi.BodyTypes;
import org.apache.camel.spi.EndpointServiceLocation;
import org.apache.camel.spi.HeaderFilterStrategy;
import org.apache.camel.spi.HeaderFilterStrategyAware;
import org.apache.camel.spi.IdempotentRepository;
import org.apache.camel.spi.Metadata;
import org.apache.camel.spi.UriEndpoint;
import org.apache.camel.spi.UriParam;
import org.apache.camel.support.ScheduledPollEndpoint;
import org.apache.camel.support.service.ServiceHelper;
import org.eclipse.angus.mail.imap.SortTerm;

import static org.apache.camel.component.mail.MailConstants.MAIL_GENERATE_MISSING_ATTACHMENT_NAMES_NEVER;
import static org.apache.camel.component.mail.MailConstants.MAIL_HANDLE_DUPLICATE_ATTACHMENT_NAMES_NEVER;

/**
 * Send emails with SMTP and receive emails by polling a mailbox with IMAP or POP3.
 */
@Metadata(aliases = { "mail", "email" })
@UriEndpoint(firstVersion = "1.0.0", scheme = "imap,imaps,pop3,pop3s,smtp,smtps", title = "IMAP,IMAPS,POP3,POP3S,SMTP,SMTPS",
             syntax = "imap:host:port", alternativeSyntax = "imap:username:password@host:port",
             category = { Category.MAIL }, headersClass = MailConstants.class)
@BodyTypes(consumerOut = @BodyType(value = { Carrier.TEXT, Carrier.STREAM, Carrier.POJO }, dependsOn = "binding",
                                   byOption = @BodyType.When(option = "mapMailMessage", value = "false",
                                                             carriers = Carrier.POJO, javaType = "jakarta.mail.Message"),
                                   description = "The content of the mail an imap or pop3 consumer reads: a String for"
                                                 + " text/plain, text/html and text/xml, a stream for another content type,"
                                                 + " and a jakarta.mail Multipart for a multipart mail, which converts to the"
                                                 + " text of its first text part, with the files in the attachments. The"
                                                 + " jakarta.mail.Message itself with mapMailMessage=false"),
           producerIn = @BodyType(value = { Carrier.NULL, Carrier.TEXT, Carrier.BYTES, Carrier.STREAM, Carrier.FILE },
                                  dependsOn = "binding",
                                  description = "The text of the mail smtp sends, in the contentType: bytes, a stream or a"
                                                + " file are read as text, so send binary content as an attachment, and no"
                                                + " body sends an empty text. A jakarta.mail MimeMessage is sent as it is,"
                                                + " and a Map or a POJO as its toString(): marshal it first"),
           producerOut = @BodyType(value = Carrier.UNCHANGED,
                                   description = "Unchanged, with the Message-ID of the mail in the CamelMailMessageId"
                                                 + " header"))
public class MailEndpoint extends ScheduledPollEndpoint implements HeaderFilterStrategyAware, EndpointServiceLocation {

    @UriParam(defaultValue = "" + MailConsumer.DEFAULT_CONSUMER_DELAY, javaType = "java.time.Duration",
              label = "consumer,scheduler",
              description = "Milliseconds before the next poll.")
    private long delay = MailConsumer.DEFAULT_CONSUMER_DELAY;

    @UriParam
    private MailConfiguration configuration;
    @UriParam(label = "advanced",
              description = "A custom MailBinding that converts between the Camel message and the mail. The options that"
                            + " configure the default binding (such as decodeFilename, mapMailMessage, maxMultipartDepth,"
                            + " headerFilterStrategy and contentTypeResolver) are not applied to a custom binding.")
    private MailBinding binding;
    @UriParam(label = "advanced",
              description = "A HeaderFilterStrategy that decides which headers of the Camel message the producer copies"
                            + " into the mail as MIME headers, and which headers of the mail the consumer maps to Camel"
                            + " headers. The default drops the headers starting with Camel, and for the consumer also the"
                            + " headers starting with mail.smtp. or mail.smtps.; the producer copies every other header,"
                            + " apart from the ones the useHeader options control.")
    private HeaderFilterStrategy headerFilterStrategy = new MailHeaderFilterStrategy();
    @UriParam(label = "advanced",
              description = "A resolver that sets the Content-Type of each attachment the producer adds, from its file"
                            + " name. When it returns null, the content type of the DataHandler of the attachment is"
                            + " used.")
    private ContentTypeResolver contentTypeResolver;
    @UriParam(label = "consumer",
              description = "The maximum number of mails the consumer consumes per poll, used when fetchSize is -1. 0 or"
                            + " a negative value (default) means no limit.")
    private int maxMessagesPerPoll;
    @UriParam(label = "consumer,filter", prefix = "searchTerm.", multiValue = true,
              description = "A jakarta.mail.search.SearchTerm that selects the mails to consume, for example by subject,"
                            + " body, from or sent date. It replaces the unseen option, so include the unseen condition"
                            + " if needed. In the endpoint URI it can also be built with the searchTerm. options"
                            + " (searchTerm.subject, searchTerm.from, searchTerm.fromSentDate=now-24h and so on), which"
                            + " match only unseen mails unless searchTerm.unseen=false. IMAP runs the search on the"
                            + " server where it can; with POP3, Jakarta Mail runs it in the client.")
    private SearchTerm searchTerm;
    @UriParam(label = "consumer,sort",
              description = "The order in which the consumer routes the mails of a poll: a comma-separated list of"
                            + " arrival, cc, date, from, size, subject and to, where reverse before a term sorts by it in"
                            + " descending order (for example reverse,date), or a SortTerm[] bean. An IMAP server with the"
                            + " SORT capability sorts the mails; otherwise (POP3, or no SORT) Camel sorts them itself."
                            + " Sorting comes before the fetchSize or maxMessagesPerPoll limit, so it also selects the"
                            + " mails a limited poll consumes.")
    private SortTerm[] sortTerm;
    @UriParam(label = "consumer,advanced",
              description = "A MailBoxPostProcessAction that the consumer calls with the folder after a poll routed its"
                            + " mails, for example to clean up old mails. It is not called when the folder is empty or"
                            + " the poll failed.")
    private MailBoxPostProcessAction postProcessAction;
    @UriParam(label = "consumer,filter",
              description = "An IdempotentRepository that lets several consumers (in one or more applications) consume"
                            + " the same mailbox: a consumer routes a mail only when it can add the key of the mail (see"
                            + " mailUidGenerator) to the repository. The key is removed again when the exchange fails, so"
                            + " the mail can be consumed again. By default no repository is used.")
    private IdempotentRepository idempotentRepository;
    @UriParam(label = "consumer,filter", defaultValue = "true",
              description = "Whether the consumer removes the key of a mail from the idempotentRepository once its"
                            + " exchange completed successfully (default), or keeps it (confirm). Removing it suits mails"
                            + " that are marked SEEN, moved or deleted, as no later poll finds them. Keep the key (false)"
                            + " when a consumed mail can match a later poll, for example with POP3 without delete=true, a"
                            + " custom searchTerm or unseen=false, so it is not consumed again.")
    private boolean idempotentRepositoryRemoveOnCommit = true;
    @UriParam(label = "consumer,advanced",
              description = "A MailUidGenerator that computes the key of a mail: the key in the idempotentRepository,"
                            + " and with POP3 the key that finds the mail again to mark it once its exchange completed."
                            + " The default uses the Message-ID header, else a hash of all the mail headers, else the"
                            + " message number.")
    private MailUidGenerator mailUidGenerator = new DefaultMailUidGenerator();

    public MailEndpoint() {
        this(null, null, null);
    }

    public MailEndpoint(String endpointUri) {
        this(endpointUri, null, new MailConfiguration());
    }

    public MailEndpoint(String uri, MailComponent component, MailConfiguration configuration) {
        super(uri, component);
        this.configuration = configuration;
        // ScheduledPollConsumer default delay is 500 millis and that is too often for polling a mailbox,
        // so we override with a new default value. End user can override this value by providing a delay parameter
        setDelay(MailConsumer.DEFAULT_CONSUMER_DELAY);
    }

    @Override
    public String getServiceUrl() {
        if (configuration != null) {
            return configuration.getProtocol() + ":" + configuration.getHost() + ":" + configuration.getPort();
        }
        return null;
    }

    @Override
    public String getServiceProtocol() {
        if (configuration != null) {
            return configuration.getProtocol();
        }
        return null;
    }

    @Override
    public Map<String, String> getServiceMetadata() {
        if (configuration != null && configuration.getUsername() != null) {
            return Map.of("username", configuration.getUsername());
        }
        return null;
    }

    @Override
    public Producer createProducer() throws Exception {
        String protocol = configuration.getProtocol();
        if (protocol.startsWith("imap") || protocol.startsWith("pop3")) {
            throw new IllegalArgumentException(
                    "Protocol " + protocol + " cannot be used for a MailProducer. Please use smtp or smtps to send mails.");
        }

        JavaMailSender sender = configuration.getJavaMailSender();
        if (sender == null) {
            // use default mail sender
            sender = configuration.createJavaMailSender(getCamelContext());
        }
        configuration.configureJavaMailSender(getCamelContext(), sender);
        return createProducer(sender);
    }

    /**
     * Creates a producer using the given sender
     */
    public Producer createProducer(JavaMailSender sender) {
        return new MailProducer(this, sender);
    }

    @Override
    public Consumer createConsumer(Processor processor) throws Exception {
        if (configuration.getProtocol().startsWith("smtp")) {
            throw new IllegalArgumentException(
                    "Protocol " + configuration.getProtocol()
                                               + " cannot be used for a MailConsumer. Please use another protocol such as pop3 or imap.");
        }

        // must use java mail sender impl as we need to get hold of a mail session
        JavaMailSender sender = configuration.createJavaMailSender(getCamelContext());
        configuration.configureJavaMailSender(getCamelContext(), sender);
        return createConsumer(processor, sender);
    }

    /**
     * Creates a consumer using the given processor and sender
     */
    public Consumer createConsumer(Processor processor, JavaMailSender sender) throws Exception {
        MailConsumer answer = new MailConsumer(this, processor, sender);
        answer.setHandleFailedMessage(configuration.isHandleFailedMessage());
        answer.setSkipFailedMessage(configuration.isSkipFailedMessage());
        answer.setMaxMessagesPerPoll(getMaxMessagesPerPoll());
        configureConsumer(answer);
        return answer;
    }

    public Exchange createExchange(Message message) {
        Exchange exchange = super.createExchange();
        exchange.setProperty(Exchange.BINDING, getBinding());
        exchange.setIn(new MailMessage(exchange, message, getConfiguration().isMapMailMessage()));
        return exchange;
    }

    @Override
    protected void doStart() throws Exception {
        // idempotent repository may be used by others, so add it as a service
        // so its stopped when CamelContext stops
        if (idempotentRepository != null) {
            getCamelContext().addService(idempotentRepository, true);
        }
        ServiceHelper.startService(idempotentRepository);
        super.doStart();
    }

    @Override
    protected void doStop() throws Exception {
        super.doStop();
        ServiceHelper.stopService(idempotentRepository);
    }

    // Properties
    // -------------------------------------------------------------------------

    public MailBinding getBinding() {
        if (binding == null) {
            boolean decode = getConfiguration() != null && getConfiguration().isDecodeFilename();
            boolean mapMailMessage = getConfiguration() != null && getConfiguration().isMapMailMessage();
            boolean failDuplicate = getConfiguration() != null && getConfiguration().isFailOnDuplicateFileAttachment();
            String generateMissingAttachmentNames = getConfiguration() != null
                    ? getConfiguration().getGenerateMissingAttachmentNames() : MAIL_GENERATE_MISSING_ATTACHMENT_NAMES_NEVER;
            String handleDuplicateAttachmentNames = getConfiguration() != null
                    ? getConfiguration().getHandleDuplicateAttachmentNames() : MAIL_HANDLE_DUPLICATE_ATTACHMENT_NAMES_NEVER;
            binding = new MailBinding(
                    headerFilterStrategy, contentTypeResolver, decode, mapMailMessage, failDuplicate,
                    generateMissingAttachmentNames,
                    handleDuplicateAttachmentNames);
            if (getConfiguration() != null) {
                binding.setMaxMultipartDepth(getConfiguration().getMaxMultipartDepth());
            }
        }
        return binding;
    }

    /**
     * A custom MailBinding that converts between the Camel message and the mail. The options that configure the default
     * binding (such as decodeFilename, mapMailMessage, maxMultipartDepth, headerFilterStrategy and contentTypeResolver)
     * are not applied to a custom binding.
     */
    public void setBinding(MailBinding binding) {
        this.binding = binding;
    }

    public MailConfiguration getConfiguration() {
        return configuration;
    }

    /**
     * Sets the Mail configuration
     */
    public void setConfiguration(MailConfiguration configuration) {
        this.configuration = configuration;
    }

    @Override
    public HeaderFilterStrategy getHeaderFilterStrategy() {
        return headerFilterStrategy;
    }

    /**
     * A HeaderFilterStrategy that decides which headers of the Camel message the producer copies into the mail as MIME
     * headers, and which headers of the mail the consumer maps to Camel headers. The default drops the headers starting
     * with Camel, and for the consumer also the headers starting with mail.smtp. or mail.smtps.; the producer copies
     * every other header, apart from the ones the useHeader options control.
     */
    @Override
    public void setHeaderFilterStrategy(HeaderFilterStrategy headerFilterStrategy) {
        this.headerFilterStrategy = headerFilterStrategy;
    }

    public ContentTypeResolver getContentTypeResolver() {
        return contentTypeResolver;
    }

    /**
     * A resolver that sets the Content-Type of each attachment the producer adds, from its file name. When it returns
     * null, the content type of the DataHandler of the attachment is used.
     */
    public void setContentTypeResolver(ContentTypeResolver contentTypeResolver) {
        this.contentTypeResolver = contentTypeResolver;
    }

    public int getMaxMessagesPerPoll() {
        return maxMessagesPerPoll;
    }

    /**
     * The maximum number of mails the consumer consumes per poll, used when fetchSize is -1. 0 or a negative value
     * (default) means no limit.
     */
    public void setMaxMessagesPerPoll(int maxMessagesPerPoll) {
        this.maxMessagesPerPoll = maxMessagesPerPoll;
    }

    public SearchTerm getSearchTerm() {
        return searchTerm;
    }

    /**
     * A jakarta.mail.search.SearchTerm that selects the mails to consume, for example by subject, body, from or sent
     * date. It replaces the unseen option, so include the unseen condition if needed. In the endpoint URI it can also
     * be built with the searchTerm. options (searchTerm.subject, searchTerm.from, searchTerm.fromSentDate=now-24h and
     * so on), which match only unseen mails unless searchTerm.unseen=false. IMAP runs the search on the server where it
     * can; with POP3, Jakarta Mail runs it in the client.
     */
    public void setSearchTerm(SearchTerm searchTerm) {
        this.searchTerm = searchTerm;
    }

    public SortTerm[] getSortTerm() {
        return sortTerm == null ? null : sortTerm.clone();
    }

    /**
     * The order in which the consumer routes the mails of a poll: a comma-separated list of arrival, cc, date, from,
     * size, subject and to, where reverse before a term sorts by it in descending order (for example reverse,date), or
     * a SortTerm[] bean. An IMAP server with the SORT capability sorts the mails; otherwise (POP3, or no SORT) Camel
     * sorts them itself. Sorting comes before the fetchSize or maxMessagesPerPoll limit, so it also selects the mails a
     * limited poll consumes.
     */
    public void setSortTerm(SortTerm[] sortTerm) {
        this.sortTerm = sortTerm == null ? null : sortTerm.clone();
    }

    public MailBoxPostProcessAction getPostProcessAction() {
        return postProcessAction;
    }

    /**
     * A MailBoxPostProcessAction that the consumer calls with the folder after a poll routed its mails, for example to
     * clean up old mails. It is not called when the folder is empty or the poll failed.
     */
    public void setPostProcessAction(MailBoxPostProcessAction postProcessAction) {
        this.postProcessAction = postProcessAction;
    }

    public IdempotentRepository getIdempotentRepository() {
        return idempotentRepository;
    }

    /**
     * An IdempotentRepository that lets several consumers (in one or more applications) consume the same mailbox: a
     * consumer routes a mail only when it can add the key of the mail (see mailUidGenerator) to the repository. The key
     * is removed again when the exchange fails, so the mail can be consumed again. By default no repository is used.
     */
    public void setIdempotentRepository(IdempotentRepository idempotentRepository) {
        this.idempotentRepository = idempotentRepository;
    }

    public boolean isIdempotentRepositoryRemoveOnCommit() {
        return idempotentRepositoryRemoveOnCommit;
    }

    /**
     * Whether the consumer removes the key of a mail from the idempotentRepository once its exchange completed
     * successfully (default), or keeps it (confirm). Removing it suits mails that are marked SEEN, moved or deleted, as
     * no later poll finds them. Keep the key (false) when a consumed mail can match a later poll, for example with POP3
     * without delete=true, a custom searchTerm or unseen=false, so it is not consumed again.
     */
    public void setIdempotentRepositoryRemoveOnCommit(boolean idempotentRepositoryRemoveOnCommit) {
        this.idempotentRepositoryRemoveOnCommit = idempotentRepositoryRemoveOnCommit;
    }

    public MailUidGenerator getMailUidGenerator() {
        return mailUidGenerator;
    }

    /**
     * A MailUidGenerator that computes the key of a mail: the key in the idempotentRepository, and with POP3 the key
     * that finds the mail again to mark it once its exchange completed. The default uses the Message-ID header, else a
     * hash of all the mail headers, else the message number.
     */
    public void setMailUidGenerator(MailUidGenerator mailUidGenerator) {
        this.mailUidGenerator = mailUidGenerator;
    }

    /**
     * Milliseconds before the next poll.
     */
    @Override
    public void setDelay(long delay) {
        super.setDelay(delay);
        this.delay = delay;
    }
}
