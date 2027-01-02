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
package org.apache.camel.component.springai.chat;

import java.io.File;
import java.io.IOException;
import java.io.InputStream;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.function.Consumer;
import java.util.stream.Collectors;

import io.micrometer.observation.ObservationRegistry;
import org.apache.camel.Exchange;
import org.apache.camel.InvalidPayloadException;
import org.apache.camel.NoSuchHeaderException;
import org.apache.camel.WrappedFile;
import org.apache.camel.component.ai.observability.GenAiErrorSupport;
import org.apache.camel.component.ai.observability.GenAiModelResolver;
import org.apache.camel.component.ai.observability.GenAiObservability;
import org.apache.camel.component.ai.observability.GenAiObservation;
import org.apache.camel.component.ai.observability.GenAiObservationContext;
import org.apache.camel.component.ai.observability.GenAiOperationName;
import org.apache.camel.component.ai.observability.GenAiUsage;
import org.apache.camel.component.ai.tool.AiToolParameterHelper;
import org.apache.camel.component.ai.tool.AiToolRegistry;
import org.apache.camel.component.ai.tool.AiToolSearch;
import org.apache.camel.component.ai.tool.AiToolSpec;
import org.apache.camel.component.springai.chat.mcp.SpringAiChatMcpManager;
import org.apache.camel.support.DefaultProducer;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.ai.chat.client.ChatClient;
import org.springframework.ai.chat.client.ChatClientAttributes;
import org.springframework.ai.chat.client.DefaultChatClient;
import org.springframework.ai.chat.client.ResponseEntity;
import org.springframework.ai.chat.client.advisor.MessageChatMemoryAdvisor;
import org.springframework.ai.chat.client.advisor.SafeGuardAdvisor;
import org.springframework.ai.chat.client.advisor.SimpleLoggerAdvisor;
import org.springframework.ai.chat.client.advisor.StructuredOutputValidationAdvisor;
import org.springframework.ai.chat.client.advisor.api.Advisor;
import org.springframework.ai.chat.client.advisor.api.MemoryAdvisor;
import org.springframework.ai.chat.client.advisor.vectorstore.QuestionAnswerAdvisor;
import org.springframework.ai.chat.client.advisor.vectorstore.VectorStoreChatMemoryAdvisor;
import org.springframework.ai.chat.memory.ChatMemory;
import org.springframework.ai.chat.messages.Message;
import org.springframework.ai.chat.messages.UserMessage;
import org.springframework.ai.chat.metadata.ChatGenerationMetadata;
import org.springframework.ai.chat.model.ChatModel;
import org.springframework.ai.chat.model.ChatResponse;
import org.springframework.ai.chat.prompt.ChatOptions;
import org.springframework.ai.chat.prompt.Prompt;
import org.springframework.ai.chat.prompt.PromptTemplate;
import org.springframework.ai.content.Media;
import org.springframework.ai.converter.BeanOutputConverter;
import org.springframework.ai.converter.ListOutputConverter;
import org.springframework.ai.converter.MapOutputConverter;
import org.springframework.ai.converter.StructuredOutputConverter;
import org.springframework.ai.document.Document;
import org.springframework.ai.model.tool.ToolCallingChatOptions;
import org.springframework.ai.session.EventFilter;
import org.springframework.ai.session.SessionService;
import org.springframework.ai.session.advisor.SessionAdvisors;
import org.springframework.ai.tool.ToolCallback;
import org.springframework.ai.tool.ToolCallbackProvider;
import org.springframework.ai.tool.resolution.ToolCallbackResolver;
import org.springframework.ai.vectorstore.SearchRequest;
import org.springframework.ai.vectorstore.VectorStore;
import org.springframework.core.convert.support.DefaultConversionService;
import org.springframework.util.MimeType;

/**
 * Producer for Spring AI Chat operations using ChatClient.
 */
public class SpringAiChatProducer extends DefaultProducer {

    private static final Logger LOG = LoggerFactory.getLogger(SpringAiChatProducer.class);
    private static volatile boolean chatModelExtractionWarnLogged;

    private ChatClient chatClient;
    private ChatModel observabilityChatModel;
    private volatile Boolean observedBySpringAi;
    private volatile Boolean toolCallsObservedBySpringAi;
    private SpringAiChatMcpManager mcpManager;
    private List<Advisor> memoryAdvisors;
    private boolean sessionMemory;
    private SafeGuardAdvisor safeguardAdvisor;

    public SpringAiChatProducer(SpringAiChatEndpoint endpoint) {
        super(endpoint);
    }

    @Override
    public SpringAiChatEndpoint getEndpoint() {
        return (SpringAiChatEndpoint) super.getEndpoint();
    }

    @Override
    protected void doStart() throws Exception {
        super.doStart();

        // Initialize ChatClient
        ChatClient configuredClient = getEndpoint().getConfiguration().getChatClient();
        ChatModel configuredChatModel = getEndpoint().getConfiguration().getChatModel();
        if (getEndpoint().getConfiguration().isToolSearch()) {
            SpringAiToolSearch.validate(getEndpoint().getConfiguration());
        }
        if (configuredClient != null) {
            // Use the provided ChatClient
            this.chatClient = configuredClient;
            if (configuredChatModel != null) {
                this.observabilityChatModel = configuredChatModel;
            } else {
                this.observabilityChatModel = extractChatModelFromClient(configuredClient);
                warnWhenObservabilityNeedsExplicitChatModel();
            }
        } else {
            // Create ChatClient from ChatModel
            ChatModel chatModel = configuredChatModel;
            if (chatModel == null) {
                throw new IllegalArgumentException(
                        "Either ChatClient or ChatModel must be configured");
            }
            this.observabilityChatModel = chatModel;

            ChatClient.Builder builder = getEndpoint().getConfiguration().isToolSearch()
                    ? ChatClient.builder(chatModel, ObservationRegistry.NOOP, null, null,
                            new SpringAiToolSearch.AdvisorBuilder(new SpringAiToolSearch(getEndpoint().getConfiguration())))
                    : ChatClient.builder(chatModel);

            // Add default advisors based on configuration
            List<Advisor> advisors = buildDefaultAdvisors();
            if (!advisors.isEmpty()) {
                builder.defaultAdvisors(advisors);
            }

            // Set default system message if configured
            String systemMessage = getEndpoint().getConfiguration().getSystemMessage();
            if (systemMessage != null) {
                Map<String, Object> systemMetadata = getEndpoint().getConfiguration().getSystemMetadata();
                if (systemMetadata != null && !systemMetadata.isEmpty()) {
                    builder.defaultSystem(s -> s.text(systemMessage).metadata(systemMetadata));
                } else {
                    builder.defaultSystem(systemMessage);
                }
            }

            this.chatClient = builder.build();
        }

        // Build the memory advisors (added per-request only when conversationId is set)
        this.memoryAdvisors = buildMemoryAdvisors();
        this.sessionMemory = memoryAdvisors != null && getEndpoint().getConfiguration().getSessionService() != null;

        // Initialize MCP clients if configured
        Map<String, Object> mcpConfig = getEndpoint().getConfiguration().getMcpServer();
        if (mcpConfig != null && !mcpConfig.isEmpty()) {
            mcpManager = new SpringAiChatMcpManager();
            mcpManager.initialize(mcpConfig, getEndpoint().getConfiguration().getMcpTimeout(),
                    getEndpoint().getCamelContext());
        }
    }

    @Override
    protected void doStop() throws Exception {
        if (mcpManager != null) {
            mcpManager.close();
            mcpManager = null;
        }
        super.doStop();
    }

    @Override
    public void process(Exchange exchange) throws Exception {
        SpringAiChatOperations operation = getEndpoint().getConfiguration().getChatOperation();

        switch (operation) {
            case CHAT_SINGLE_MESSAGE:
                processSingleMessage(exchange);
                break;
            case CHAT_SINGLE_MESSAGE_WITH_PROMPT:
                processSingleMessageWithPrompt(exchange);
                break;
            case CHAT_MULTIPLE_MESSAGES:
                processMultipleMessages(exchange);
                break;
            default:
                throw new IllegalArgumentException("Unsupported operation: " + operation);
        }
    }

    private void processSingleMessage(Exchange exchange) throws Exception {
        // Get the message body
        final Object messageBody = exchange.getIn().getMandatoryBody();

        ChatClient.ChatClientRequestSpec request = chatClient.prompt();

        // Check for manual augmented data for RAG
        String userMessageText = null;
        List<Document> augmentedData = exchange.getIn().getHeader(SpringAiChatConstants.AUGMENTED_DATA, List.class);

        // Warn if both automatic RAG (QuestionAnswerAdvisor) and manual RAG (AUGMENTED_DATA header) are configured
        if (augmentedData != null && !augmentedData.isEmpty() && isQuestionAnswerAdvisorConfigured()) {
            LOG.warn("Both AUGMENTED_DATA header and QuestionAnswerAdvisor (VectorStore) are configured. " +
                     "This may result in redundant or conflicting context being added to the prompt. " +
                     "Consider using only one RAG method: either automatic (QuestionAnswerAdvisor) or manual (AUGMENTED_DATA header).");
        }

        // A File, Path or InputStream of an image, audio, video or document is media, otherwise it is read as text
        String bodyMediaType = bodyMediaType(exchange, messageBody);

        // Handle different body types
        if (messageBody instanceof String stringBody) {
            userMessageText = stringBody;
        } else if (messageBody instanceof UserMessage userMsg) {
            userMessageText = userMsg.getText();
            // If there's media, we need to handle it differently using additive builder
            if (!userMsg.getMedia().isEmpty()) {
                applyUserMessageWithMedia(request, exchange, userMsg.getText(), userMsg.getMedia());
                userMessageText = null; // Already handled
            }
        } else if (messageBody instanceof Message message) {
            // Note: Using request.messages() here replaces the entire message list,
            // which will ignore any default system message configured in doStart() or via headers.
            // This is intentional for the CHAT_SINGLE_MESSAGE operation when a complete Message is provided.
            request.messages(message);
        } else if (messageBody instanceof WrappedFile) {
            // Handle single WrappedFile for multimodal content
            WrappedFile<?> wrappedFile = (WrappedFile<?>) messageBody;
            String userText = getUserMessageText(exchange);
            List<Media> mediaList = convertWrappedFilesToMedia(exchange, List.of(wrappedFile));
            applyUserMessageWithMedia(request, exchange, userText, mediaList);
        } else if (messageBody instanceof List) {
            // Handle List<WrappedFile> for multimodal content with multiple files
            List<?> list = (List<?>) messageBody;
            if (!list.isEmpty() && list.get(0) instanceof WrappedFile) {
                @SuppressWarnings("unchecked")
                List<WrappedFile<?>> wrappedFiles = (List<WrappedFile<?>>) list;
                String userText = getUserMessageText(exchange);
                List<Media> mediaList = convertWrappedFilesToMedia(exchange, wrappedFiles);
                applyUserMessageWithMedia(request, exchange, userText, mediaList);
            } else {
                throw new IllegalArgumentException(
                        "List body must contain WrappedFile objects. Got: "
                                                   + (list.isEmpty() ? "empty list" : list.get(0).getClass().getName()));
            }
        } else if (messageBody instanceof byte[] bytes) {
            // Handle multimodal content (image or audio)
            UserMessage multimodalMessage = createMultimodalMessage(exchange, bytes);
            applyUserMessageWithMedia(request, exchange, multimodalMessage.getText(), multimodalMessage.getMedia());
        } else if (bodyMediaType != null) {
            // A java.io.File, Path or InputStream of an image, audio, video or document is sent as media
            String userText = getUserMessageText(exchange);
            byte[] data = messageBody instanceof InputStream stream
                    ? streamToByteArray(stream, exchange) : fileToByteArray(toFile(messageBody), exchange);
            Media media = Media.builder()
                    .mimeType(MimeType.valueOf(bodyMediaType))
                    .data(data)
                    .build();
            applyUserMessageWithMedia(request, exchange, userText, List.of(media));
        } else {
            String text = exchange.getIn().getBody(String.class);
            if (text != null) {
                userMessageText = text;
            } else {
                throw new IllegalArgumentException(
                        "Unsupported message type: " + messageBody.getClass().getName()
                                                   + ". Expected String, byte[], File, Path, InputStream, WrappedFile, List<WrappedFile>, or org.springframework.ai.chat.messages.Message");
            }
        }

        // Apply augmented data to user message if provided
        if (userMessageText != null && augmentedData != null && !augmentedData.isEmpty()) {
            String context = augmentedData.stream()
                    .map(Document::getText)
                    .collect(Collectors.joining("\n\n"));
            userMessageText = formatRagPrompt(context, userMessageText);
        }

        // Set the user message if we have one
        if (userMessageText != null) {
            applyUserMessageWithText(request, exchange, userMessageText);
        }

        // Apply configuration and headers (augmented data is already handled above)
        applyRequestOptions(request, exchange);

        // Execute the request with entity or structured output handling
        executeRequest(request, exchange);
    }

    /**
     * Process a single message using a PromptTemplate.
     * <p>
     * This method passes ALL messages from the rendered PromptTemplate to the ChatClient, including SystemMessage and
     * UserMessage. This allows templates to define both system roles and user messages.
     * </p>
     */
    private void processSingleMessageWithPrompt(Exchange exchange) throws NoSuchHeaderException, InvalidPayloadException {
        // Get the prompt template from header
        final String promptTemplateText
                = exchange.getIn().getHeader(SpringAiChatConstants.PROMPT_TEMPLATE, String.class);
        if (promptTemplateText == null) {
            throw new NoSuchHeaderException(
                    "The promptTemplate is a required header for CHAT_SINGLE_MESSAGE_WITH_PROMPT operation",
                    exchange,
                    SpringAiChatConstants.PROMPT_TEMPLATE);
        }

        // Get variables from message body
        Map<String, Object> variables = exchange.getIn().getMandatoryBody(Map.class);

        // Create prompt using Spring AI's PromptTemplate
        PromptTemplate template = new PromptTemplate(promptTemplateText);
        Prompt prompt = template.create(variables);

        // Pass ALL messages from the prompt template (including SystemMessage, UserMessage, etc.)
        ChatClient.ChatClientRequestSpec request = chatClient.prompt()
                .messages(prompt.getInstructions());

        // Apply configuration and headers
        applyRequestOptions(request, exchange);

        // Execute the request with entity or structured output handling
        executeRequest(request, exchange);
    }

    private void processMultipleMessages(Exchange exchange) throws InvalidPayloadException {
        // Get messages from body: a Spring AI Message is sent as is, and a text as a UserMessage
        List<?> body = exchange.getIn().getMandatoryBody(List.class);
        List<Message> messages = new ArrayList<>(body.size());
        for (Object element : body) {
            if (element instanceof Message message) {
                messages.add(message);
            } else if (element instanceof CharSequence text) {
                messages.add(new UserMessage(text.toString()));
            } else {
                throw new IllegalArgumentException(
                        "CHAT_MULTIPLE_MESSAGES needs a List of org.springframework.ai.chat.messages.Message or String."
                                                   + " Got an element of type: "
                                                   + (element == null ? "null" : element.getClass().getName()));
            }
        }

        ChatClient.ChatClientRequestSpec request = chatClient.prompt().messages(messages);

        // Apply configuration and headers
        applyRequestOptions(request, exchange);

        // Execute the request with entity or structured output handling
        executeRequest(request, exchange);
    }

    private UserMessage createMultimodalMessage(Exchange exchange, byte[] mediaData) {
        String userMessageText = getUserMessageText(exchange);

        // Get media type from header or try to detect
        String mediaTypeStr = exchange.getIn().getHeader(SpringAiChatConstants.MEDIA_TYPE, String.class);
        if (mediaTypeStr == null) {
            // Default to image/png if not specified
            mediaTypeStr = "image/png";
        }

        MimeType mimeType = MimeType.valueOf(mediaTypeStr);
        Media media = Media.builder()
                .mimeType(mimeType)
                .data(mediaData)
                .build();

        return UserMessage.builder()
                .text(userMessageText)
                .media(media)
                .build();
    }

    /**
     * Get the text that goes with a media body from the header or the configuration. Spring AI needs a text in the user
     * message, so a media body without one fails here, before the media is read.
     */
    private String getUserMessageText(Exchange exchange) {
        String userMessageText = exchange.getIn().getHeader(SpringAiChatConstants.USER_MESSAGE, String.class);
        if (userMessageText == null || userMessageText.isBlank()) {
            userMessageText = getEndpoint().getConfiguration().getUserMessage();
        }
        if (userMessageText == null || userMessageText.isBlank()) {
            throw new IllegalArgumentException(
                    "A media body (byte[], File, Path, InputStream or WrappedFile) needs the text of the user message:"
                                               + " set the userMessage option or the "
                                               + SpringAiChatConstants.USER_MESSAGE + " header");
        }
        return userMessageText;
    }

    /**
     * The media type of a File, Path or InputStream body when it is an image, audio, video or document, or null when it
     * is text, another or an unknown type, or another body.
     */
    private String bodyMediaType(Exchange exchange, Object body) {
        String mediaType;
        if (body instanceof File || body instanceof Path) {
            mediaType = exchange.getIn().getHeader(SpringAiChatConstants.MEDIA_TYPE, String.class);
            if (mediaType == null) {
                mediaType = exchange.getIn().getHeader(SpringAiChatConstants.FILE_CONTENT_TYPE, String.class);
            }
            if (mediaType == null) {
                mediaType = mimeTypeFromFileName(
                        body instanceof Path path ? String.valueOf(path.getFileName()) : ((File) body).getName());
            }
        } else if (body instanceof InputStream) {
            mediaType = exchange.getIn().getHeader(SpringAiChatConstants.MEDIA_TYPE, String.class);
            if (mediaType == null) {
                mediaType = exchange.getIn().getHeader(SpringAiChatConstants.FILE_CONTENT_TYPE, String.class);
            }
            if (mediaType == null) {
                mediaType = exchange.getIn().getHeader(SpringAiChatConstants.CONTENT_TYPE, String.class);
            }
            if (mediaType == null) {
                String fileName = exchange.getIn().getHeader(SpringAiChatConstants.FILE_NAME, String.class);
                mediaType = fileName != null ? mimeTypeFromFileName(fileName) : null;
            }
        } else {
            return null;
        }
        return mediaType != null && isMediaType(mediaType) ? mediaType : null;
    }

    /**
     * Whether the media type is an image, audio, video or document (PDF, Word or Excel) to send as media
     */
    private static boolean isMediaType(String mediaType) {
        String type = mediaType.trim().toLowerCase(Locale.ROOT);
        return type.startsWith("image/") || type.startsWith("audio/") || type.startsWith("video/")
                || type.startsWith("application/pdf")
                || type.startsWith("application/msword")
                || type.startsWith("application/vnd.ms-excel")
                || type.startsWith("application/vnd.openxmlformats-officedocument.");
    }

    private static File toFile(Object body) {
        return body instanceof Path path ? path.toFile() : (File) body;
    }

    /**
     * Read a stream body with the same size limit as a file
     */
    private byte[] streamToByteArray(InputStream stream, Exchange exchange) {
        long maxSize = getMaxFileSize(exchange);
        try {
            if (maxSize <= 0) {
                return stream.readAllBytes();
            }
            byte[] data = stream.readNBytes((int) Math.min(maxSize + 1, Integer.MAX_VALUE));
            if (data.length > maxSize) {
                throw new IllegalArgumentException(
                        String.format("Stream size exceeds maximum allowed size (%d bytes)", maxSize));
            }
            return data;
        } catch (IOException e) {
            throw new IllegalArgumentException("Failed to read the stream of the message body", e);
        }
    }

    /**
     * Convert a list of WrappedFile objects to Media objects
     */
    private List<Media> convertWrappedFilesToMedia(Exchange exchange, List<WrappedFile<?>> wrappedFiles) {
        List<Media> mediaList = new ArrayList<>();

        for (WrappedFile<?> wrappedFile : wrappedFiles) {
            // Unwrap the file
            Object fileObj = wrappedFile.getFile();
            if (fileObj == null) {
                throw new IllegalArgumentException("WrappedFile contains null file");
            }
            if (!(fileObj instanceof File)) {
                throw new IllegalArgumentException(
                        "WrappedFile must contain a java.io.File instance, got: " + fileObj.getClass().getName());
            }

            File file = (File) fileObj;

            // Detect MIME type
            String mimeTypeStr = detectMimeType(file, exchange);
            MimeType mimeType = MimeType.valueOf(mimeTypeStr);

            // Convert file to byte array with size validation
            byte[] fileData = fileToByteArray(file, exchange);

            // Create Media object
            Media media = Media.builder()
                    .mimeType(mimeType)
                    .data(fileData)
                    .build();

            mediaList.add(media);
        }

        return mediaList;
    }

    /**
     * Detect MIME type from file extension and component headers Priority: 1) CamelSpringAiChatMediaType header, 2)
     * Component-specific headers (FILE_CONTENT_TYPE, etc.), 3) Auto-detection from extension, 4) Default to image/png
     */
    private String detectMimeType(File file, Exchange exchange) {
        // First check if MIME type is provided in spring-ai-chat specific header (highest priority)
        String mediaTypeStr = exchange.getIn().getHeader(SpringAiChatConstants.MEDIA_TYPE, String.class);
        if (mediaTypeStr != null) {
            return mediaTypeStr;
        }

        // Check for file component's content type header (camel-file, camel-ftp, camel-sftp, camel-smb)
        String fileContentType = exchange.getIn().getHeader(SpringAiChatConstants.FILE_CONTENT_TYPE, String.class);
        if (fileContentType != null) {
            return fileContentType;
        }

        // Auto-detect from file extension
        String mimeType = mimeTypeFromFileName(file.getName());
        if (mimeType != null) {
            return mimeType;
        }

        // Default to image/png if extension not recognized
        LOG.debug("Could not detect MIME type from file extension: {}, defaulting to image/png", file.getName());
        return "image/png";
    }

    /**
     * The MIME type of a file name by its extension, or null when the extension is not known
     */
    private static String mimeTypeFromFileName(String name) {
        String fileName = name.toLowerCase(Locale.ROOT);

        // Image formats (matching Spring AI Media.Format constants)
        if (fileName.endsWith(".png")) {
            return "image/png";
        } else if (fileName.endsWith(".jpg") || fileName.endsWith(".jpeg")) {
            return "image/jpeg";
        } else if (fileName.endsWith(".gif")) {
            return "image/gif";
        } else if (fileName.endsWith(".webp")) {
            return "image/webp";
        } else if (fileName.endsWith(".bmp")) {
            return "image/bmp";
        } else if (fileName.endsWith(".tiff") || fileName.endsWith(".tif")) {
            return "image/tiff";
        } else if (fileName.endsWith(".svg")) {
            return "image/svg+xml";
        }
        // Video formats (matching Spring AI Media.Format constants)
        else if (fileName.endsWith(".mp4")) {
            return "video/mp4";
        } else if (fileName.endsWith(".webm")) {
            return "video/webm";
        } else if (fileName.endsWith(".mov")) {
            return "video/quicktime";
        } else if (fileName.endsWith(".mkv")) {
            return "video/x-matroska";
        } else if (fileName.endsWith(".flv")) {
            return "video/x-flv";
        } else if (fileName.endsWith(".mpeg") || fileName.endsWith(".mpg")) {
            return "video/mpeg";
        } else if (fileName.endsWith(".wmv")) {
            return "video/x-ms-wmv";
        } else if (fileName.endsWith(".3gp")) {
            return "video/3gpp";
        }
        // Audio formats (using standard MIME types)
        else if (fileName.endsWith(".wav")) {
            return "audio/wav";
        } else if (fileName.endsWith(".mp3")) {
            return "audio/mpeg"; // Correct MIME type for MP3
        } else if (fileName.endsWith(".ogg")) {
            return "audio/ogg";
        } else if (fileName.endsWith(".m4a")) {
            return "audio/mp4"; // Standard MIME type for M4A
        } else if (fileName.endsWith(".flac")) {
            return "audio/flac";
        }
        // Document formats (matching Spring AI Media.Format constants)
        else if (fileName.endsWith(".pdf")) {
            return "application/pdf";
        } else if (fileName.endsWith(".csv")) {
            return "text/csv";
        } else if (fileName.endsWith(".doc")) {
            return "application/msword";
        } else if (fileName.endsWith(".docx")) {
            return "application/vnd.openxmlformats-officedocument.wordprocessingml.document";
        } else if (fileName.endsWith(".xls")) {
            return "application/vnd.ms-excel";
        } else if (fileName.endsWith(".xlsx")) {
            return "application/vnd.openxmlformats-officedocument.spreadsheetml.sheet";
        } else if (fileName.endsWith(".html") || fileName.endsWith(".htm")) {
            return "text/html";
        } else if (fileName.endsWith(".txt")) {
            return "text/plain";
        } else if (fileName.endsWith(".md")) {
            return "text/markdown";
        }
        return null;
    }

    /**
     * Convert a File to byte array with size validation
     */
    private byte[] fileToByteArray(File file, Exchange exchange) {
        long fileSize = file.length();
        long maxSize = getMaxFileSize(exchange);

        // Validate file size if max size is set (0 means no limit)
        if (maxSize > 0 && fileSize > maxSize) {
            throw new IllegalArgumentException(
                    String.format("File size (%d bytes) exceeds maximum allowed size (%d bytes): %s",
                            fileSize, maxSize, file.getAbsolutePath()));
        }

        try {
            return Files.readAllBytes(file.toPath());
        } catch (IOException e) {
            throw new IllegalArgumentException("Failed to read file: " + file.getAbsolutePath(), e);
        }
    }

    /**
     * Get max file size from header (priority) or configuration
     */
    private long getMaxFileSize(Exchange exchange) {
        if (exchange != null) {
            Long headerMaxSize = exchange.getIn().getHeader(SpringAiChatConstants.MAX_FILE_SIZE, Long.class);
            if (headerMaxSize != null) {
                return headerMaxSize;
            }
        }
        return getEndpoint().getConfiguration().getMaxFileSize();
    }

    private void applyRequestOptions(ChatClient.ChatClientRequestSpec request, Exchange exchange) {
        // Apply system message from header (overrides configuration)
        String systemMessage = exchange.getIn().getHeader(SpringAiChatConstants.SYSTEM_MESSAGE, String.class);
        if (systemMessage != null) {
            Map<String, Object> systemMetadata = getSystemMetadata(exchange);
            final String finalSystemMessage = systemMessage;
            if (request instanceof DefaultChatClient.DefaultChatClientRequestSpec spec) {
                // Spring AI merges into the metadata of the systemMessage option, which the header replaces
                spec.getSystemMetadata().clear();
            }
            request.system(s -> {
                s.text(finalSystemMessage);
                if (systemMetadata != null && !systemMetadata.isEmpty()) {
                    s.metadata(systemMetadata);
                }
            });
        }

        // Note: Augmented data is handled in the calling method for better control

        // Get tool callbacks first if tags are configured
        List<ToolCallback> toolCallbacks = getToolCallbacksForTags(getEndpoint().getConfiguration().getTags(), exchange);

        // Apply chat options from configuration and headers using ToolCallingChatOptions
        // This ensures tool callbacks are properly included in the options
        ToolCallingChatOptions.Builder optionsBuilder = ToolCallingChatOptions.builder();

        // Collect the tool callbacks from every source keyed by tool name. Spring AI 2.0 rejects duplicate
        // tool names, so a tool reachable through more than one source must be registered only once.
        Map<String, ToolCallback> callbacksByName = new LinkedHashMap<>();
        for (ToolCallback callback : toolCallbacks) {
            callbacksByName.putIfAbsent(callback.getToolDefinition().name(), callback);
        }
        List<ToolCallback> configuredCallbacks = getEndpoint().getConfiguration().getToolCallbacks();
        if (configuredCallbacks != null) {
            for (ToolCallback callback : configuredCallbacks) {
                callbacksByName.putIfAbsent(callback.getToolDefinition().name(), callback);
            }
        }

        // Apply tool names by resolving them to ToolCallback instances
        String toolNames = exchange.getIn().getHeader(SpringAiChatConstants.TOOL_NAMES, String.class);
        if (toolNames == null) {
            toolNames = getEndpoint().getConfiguration().getToolNames();
        }
        if (toolNames != null && !toolNames.trim().isEmpty()) {
            List<String> names = Arrays.stream(toolNames.split(","))
                    .map(String::trim)
                    .filter(s -> !s.isEmpty())
                    .toList();
            for (ToolCallback callback : resolveToolCallbacksByName(names, callbacksByName)) {
                callbacksByName.putIfAbsent(callback.getToolDefinition().name(), callback);
            }
            LOG.debug("Resolved tool names {} to ToolCallbacks", names);
        }

        Set<String> searchableNames = new LinkedHashSet<>();
        if (getEndpoint().getConfiguration().isToolSearch()) {
            for (String name : searchableRouteToolNames(getEndpoint().getConfiguration().getTags())) {
                if (callbacksByName.containsKey(name)) {
                    searchableNames.add(name);
                }
            }
            if (mcpManager != null && mcpManager.getToolCallbackProvider() != null) {
                for (ToolCallback callback : mcpManager.getToolCallbackProvider().getToolCallbacks()) {
                    String name = callback.getToolDefinition().name();
                    if (callbacksByName.putIfAbsent(name, callback) == null) {
                        searchableNames.add(name);
                    }
                }
            }
            if (callbacksByName.containsKey(AiToolSearch.TOOL_NAME)) {
                throw new IllegalArgumentException(
                        "Tool name '" + AiToolSearch.TOOL_NAME + "' is reserved while toolSearch=true");
            }
            List<ToolCallback> catalogue = List.copyOf(callbacksByName.values());
            Set<String> searchable = Set.copyOf(searchableNames);
            request.advisors(advisor -> advisor.param(SpringAiToolSearch.CATALOGUE, catalogue));
            request.advisors(advisor -> advisor.param(SpringAiToolSearch.SEARCHABLE, searchable));
            String conversationId = exchange.getIn().getHeader(SpringAiChatConstants.CONVERSATION_ID, String.class);
            if (conversationId != null && !conversationId.isBlank()) {
                request.advisors(advisor -> advisor.param(SpringAiToolSearch.CONVERSATION, conversationId));
            }
        }

        if (!callbacksByName.isEmpty()) {
            LOG.debug("Adding {} tool callbacks to ToolCallingChatOptions: {}",
                    callbacksByName.size(), callbacksByName.keySet());
            optionsBuilder.toolCallbacks(List.copyOf(callbacksByName.values()));
        }

        // Check configuration first
        if (getEndpoint().getConfiguration().getTemperature() != null) {
            optionsBuilder.temperature(getEndpoint().getConfiguration().getTemperature());
        }
        if (getEndpoint().getConfiguration().getMaxTokens() != null) {
            optionsBuilder.maxTokens(getEndpoint().getConfiguration().getMaxTokens());
        }
        if (getEndpoint().getConfiguration().getTopP() != null) {
            optionsBuilder.topP(getEndpoint().getConfiguration().getTopP());
        }
        if (getEndpoint().getConfiguration().getTopKSampling() != null) {
            optionsBuilder.topK(getEndpoint().getConfiguration().getTopKSampling());
        }

        // Headers override configuration
        Double temperature = exchange.getIn().getHeader(SpringAiChatConstants.TEMPERATURE, Double.class);
        if (temperature != null) {
            optionsBuilder.temperature(temperature);
        }

        Integer maxTokens = exchange.getIn().getHeader(SpringAiChatConstants.MAX_TOKENS, Integer.class);
        if (maxTokens != null) {
            optionsBuilder.maxTokens(maxTokens);
        }

        Double topP = exchange.getIn().getHeader(SpringAiChatConstants.TOP_P, Double.class);
        if (topP != null) {
            optionsBuilder.topP(topP);
        }

        Integer topK = exchange.getIn().getHeader(SpringAiChatConstants.TOP_K, Integer.class);
        if (topK != null) {
            optionsBuilder.topK(topK);
        }

        // Spring AI 2.0 takes the options builder rather than a built ChatOptions instance
        request.options(optionsBuilder);

        // Add MCP tool callbacks if MCP servers are configured. Tool search merges them into the shared catalogue above
        // so route and MCP tools are ranked together; tools/list still ran when the provider was created.
        if (!getEndpoint().getConfiguration().isToolSearch()
                && mcpManager != null && mcpManager.getToolCallbackProvider() != null) {
            request.toolCallbacks(mcpManager.getToolCallbackProvider());
            LOG.debug("Added MCP tool callback provider");
        }

        // Apply tool context if configured
        Map<String, Object> toolContext = getToolContext(exchange);
        if (toolContext != null && !toolContext.isEmpty()) {
            request.toolContext(toolContext);
            LOG.debug("Added tool context with {} entries", toolContext.size());
        }

        // The conversation id goes to every memory advisor, also those of the advisors option or of a configured
        // chatClient. The memory advisors of the endpoint are added per-request only when it is set.
        String conversationId = exchange.getIn().getHeader(SpringAiChatConstants.CONVERSATION_ID, String.class);
        if (conversationId != null) {
            // SessionAdvisors.session sets the same key, MemoryAdvisor.CONVERSATION_ID, and rejects a blank id. The
            // session advisors create the session on first use.
            Consumer<ChatClient.AdvisorSpec> conversation = sessionMemory
                    ? SessionAdvisors.session(conversationId)
                    : a -> a.param(MemoryAdvisor.CONVERSATION_ID, conversationId);
            if (memoryAdvisors != null) {
                request.advisors(memoryAdvisors);
            }
            request.advisors(conversation);
        }

        // Apply SafeGuard advisor overrides if provided via headers
        applySafeguardHeaderOverrides(request, exchange);

        // Apply custom advisors from headers if provided
        applyCustomAdvisorsFromHeaders(request, exchange);
    }

    /**
     * Apply SafeGuard advisor configuration overrides from headers
     */
    private void applySafeguardHeaderOverrides(ChatClient.ChatClientRequestSpec request, Exchange exchange) {
        String sensitiveWords = exchange.getIn().getHeader(SpringAiChatConstants.SAFEGUARD_SENSITIVE_WORDS, String.class);
        String failureResponse = exchange.getIn().getHeader(SpringAiChatConstants.SAFEGUARD_FAILURE_RESPONSE, String.class);
        Integer order = exchange.getIn().getHeader(SpringAiChatConstants.SAFEGUARD_ORDER, Integer.class);

        List<String> headerWords = parseSensitiveWords(sensitiveWords);
        if (!headerWords.isEmpty() || failureResponse != null || order != null) {
            // the header words are added to the words of the option, so a message header cannot switch them off
            Set<String> words = new LinkedHashSet<>(
                    parseSensitiveWords(getEndpoint().getConfiguration().getSafeguardSensitiveWords()));
            words.addAll(headerWords);
            String finalSensitiveWords = String.join(",", words);
            String finalFailureResponse = failureResponse != null
                    ? failureResponse
                    : getEndpoint().getConfiguration().getSafeguardFailureResponse();
            Integer finalOrder = order != null
                    ? order
                    : getEndpoint().getConfiguration().getSafeguardOrder();

            SafeGuardAdvisor requestAdvisor
                    = buildSafeguardAdvisor(finalSensitiveWords, finalFailureResponse, finalOrder, true);
            if (requestAdvisor == null) {
                return;
            }
            if (safeguardAdvisor != null
                    && request instanceof DefaultChatClient.DefaultChatClientRequestSpec spec) {
                // the advisor of the safeguardSensitiveWords option would run first and answer with its own response
                spec.getAdvisors().replaceAll(a -> a == safeguardAdvisor ? requestAdvisor : a);
            } else {
                request.advisors(requestAdvisor);
            }
        }
    }

    /**
     * Apply custom advisors from headers to the request
     */
    @SuppressWarnings("unchecked")
    private void applyCustomAdvisorsFromHeaders(ChatClient.ChatClientRequestSpec request, Exchange exchange) {
        List<Advisor> customAdvisors = exchange.getIn().getHeader(SpringAiChatConstants.ADVISORS, List.class);

        if (customAdvisors != null && !customAdvisors.isEmpty()) {
            // Add each custom advisor individually to the request
            for (Advisor advisor : customAdvisors) {
                request.advisors(advisor);
            }
            LOG.debug("Added {} custom advisors from headers", customAdvisors.size());
        }
    }

    private void populateResponse(ChatResponse response, Exchange exchange) {
        String responseText = response.getResult().getOutput().getText();
        exchange.getMessage().setBody(responseText);
        exchange.getMessage().setHeader(SpringAiChatConstants.CHAT_RESPONSE, responseText);

        populateTokenUsage(response, exchange);
        populateResponseMetadata(response, exchange);
    }

    private void populateTokenUsage(ChatResponse response, Exchange exchange) {
        // Add token usage information if available
        if (response.getMetadata() != null && response.getMetadata().getUsage() != null) {
            var usage = response.getMetadata().getUsage();
            exchange.getMessage().setHeader(SpringAiChatConstants.INPUT_TOKEN_COUNT,
                    usage.getPromptTokens());
            exchange.getMessage().setHeader(SpringAiChatConstants.OUTPUT_TOKEN_COUNT,
                    usage.getCompletionTokens());
            exchange.getMessage().setHeader(SpringAiChatConstants.TOTAL_TOKEN_COUNT,
                    usage.getTotalTokens());
        }
    }

    private void populateResponseMetadata(ChatResponse response, Exchange exchange) {
        // The reasoning of this reply only, so a header of an earlier call does not stay
        String reasoning = reasoningText(response);
        if (reasoning != null) {
            exchange.getMessage().setHeader(SpringAiChatConstants.REASONING, reasoning);
        } else {
            exchange.getMessage().removeHeader(SpringAiChatConstants.REASONING);
        }

        // Add response metadata if available
        if (response.getMetadata() != null) {
            var responseMetadata = response.getMetadata();

            // Model name
            if (responseMetadata.getModel() != null) {
                exchange.getMessage().setHeader(SpringAiChatConstants.MODEL_NAME,
                        responseMetadata.getModel());
            }

            // Response ID
            if (responseMetadata.getId() != null) {
                exchange.getMessage().setHeader(SpringAiChatConstants.RESPONSE_ID,
                        responseMetadata.getId());
            }

            // Finish reason is on the Generation metadata, not the Response metadata. Its category is the same for every
            // provider, unlike the finish reason. A finish reason of an earlier call does not stay next to the category
            // of this one
            ChatGenerationMetadata generationMetadata
                    = response.getResult() != null ? response.getResult().getMetadata() : null;
            String finishReason = null;
            String finishReasonCategory = null;
            if (generationMetadata != null) {
                finishReason = generationMetadata.getFinishReason();
                finishReasonCategory = generationMetadata.getFinishReasonCategory().name();
                if (finishReason != null) {
                    exchange.getMessage().setHeader(SpringAiChatConstants.FINISH_REASON, finishReason);
                } else {
                    exchange.getMessage().removeHeader(SpringAiChatConstants.FINISH_REASON);
                }
                exchange.getMessage().setHeader(SpringAiChatConstants.FINISH_REASON_CATEGORY, finishReasonCategory);
            }

            // Full metadata map for advanced users
            // This includes all metadata fields in a single map
            Map<String, Object> metadataMap = new HashMap<>();
            if (responseMetadata.getId() != null) {
                metadataMap.put("id", responseMetadata.getId());
            }
            if (responseMetadata.getModel() != null) {
                metadataMap.put("model", responseMetadata.getModel());
            }
            // Add finish reason and its category from generation metadata
            if (finishReason != null) {
                metadataMap.put("finishReason", finishReason);
            }
            if (finishReasonCategory != null) {
                metadataMap.put("finishReasonCategory", finishReasonCategory);
            }
            if (reasoning != null) {
                metadataMap.put("reasoning", reasoning);
            }
            if (responseMetadata.getUsage() != null) {
                metadataMap.put("usage", responseMetadata.getUsage());
            }
            // Add rate limit info if available
            if (responseMetadata.getRateLimit() != null) {
                metadataMap.put("rateLimit", responseMetadata.getRateLimit());
            }
            // Add prompt metadata if available
            if (responseMetadata.getPromptMetadata() != null) {
                metadataMap.put("promptMetadata", responseMetadata.getPromptMetadata());
            }

            if (!metadataMap.isEmpty()) {
                exchange.getMessage().setHeader(SpringAiChatConstants.RESPONSE_METADATA, metadataMap);
            }
        }
    }

    /**
     * The reasoning of the reply as text: the text of each reasoning part, or its summary when the provider returns
     * only a summary. A redacted part has neither and is left out.
     *
     * @return the reasoning, or {@code null} when the reply has none
     */
    private static String reasoningText(ChatResponse response) {
        if (response.getResult() == null) {
            return null;
        }
        String reasoning = response.getResult().getOutput().getReasoning().stream()
                .map(part -> part.text() != null && !part.text().isBlank() ? part.text() : part.summary())
                .filter(text -> text != null && !text.isBlank())
                .collect(Collectors.joining("\n\n"));
        return reasoning.isEmpty() ? null : reasoning;
    }

    @SuppressWarnings("unchecked")
    private Map<String, Object> getUserMetadata(Exchange exchange) {
        // Check if metadata is provided via header (takes highest priority)
        Map<String, Object> metadata = exchange.getIn().getHeader(SpringAiChatConstants.USER_METADATA, Map.class);

        if (metadata != null) {
            return metadata;
        }

        // Check configuration for metadata
        return getEndpoint().getConfiguration().getUserMetadata();
    }

    @SuppressWarnings("unchecked")
    private Map<String, Object> getSystemMetadata(Exchange exchange) {
        // Check if metadata is provided via header (takes highest priority)
        Map<String, Object> metadata = exchange.getIn().getHeader(SpringAiChatConstants.SYSTEM_METADATA, Map.class);

        if (metadata != null) {
            return metadata;
        }

        // Check configuration for metadata
        return getEndpoint().getConfiguration().getSystemMetadata();
    }

    @SuppressWarnings("unchecked")
    private Map<String, Object> getToolContext(Exchange exchange) {
        Map<String, Object> headerContext = exchange.getIn().getHeader(SpringAiChatConstants.TOOL_CONTEXT, Map.class);
        Map<String, Object> configContext = getEndpoint().getConfiguration().getToolContext();

        if (headerContext != null && configContext != null) {
            // Merge: header overrides config
            Map<String, Object> merged = new HashMap<>(configContext);
            merged.putAll(headerContext);
            return merged;
        }
        return headerContext != null ? headerContext : configContext;
    }

    private Class<?> getEntityClass(Exchange exchange) {
        // Check if entity class is provided via header (takes highest priority)
        Class<?> entityClass = exchange.getIn().getHeader(SpringAiChatConstants.ENTITY_CLASS, Class.class);

        if (entityClass != null) {
            return entityClass;
        }

        // Check configuration for entity class
        return getEndpoint().getConfiguration().getEntityClass();
    }

    /**
     * Process a chat request with entity conversion.
     * <p>
     * This method executes the chat request and automatically converts the AI model's response into a Java entity
     * object using Spring AI's entity conversion mechanism. The conversion leverages the model's ability to generate
     * structured output that matches the entity class structure.
     * </p>
     *
     * @param request     the configured chat client request
     * @param exchange    the Camel exchange
     * @param entityClass the target class to convert the response into
     * @param <T>         the type of the entity
     */
    private <T> void processEntityRequest(
            ChatClient.ChatClientRequestSpec request, Exchange exchange, Class<T> entityClass) {
        GenAiObservationContext observationContext = buildObservationContext(exchange);
        GenAiObservation observation = GenAiObservability.start(exchange, observationContext);
        try {
            ResponseEntity<ChatResponse, T> responseEntity = request.call().responseEntity(entityClass);
            ChatResponse chatResponse = responseEntity.response();
            T entity = responseEntity.entity();
            recordObservationSuccess(observation, chatResponse, observationContext.requestModel());
            populateTokenUsage(chatResponse, exchange);
            populateResponseMetadata(chatResponse, exchange);
            exchange.getMessage().setBody(entity);
            LOG.debug("Converted response to entity of type: {}", entityClass.getName());
        } catch (RuntimeException e) {
            GenAiErrorSupport.apply(exchange, e);
            observation.recordError(e);
            throw e;
        } finally {
            observation.close();
        }
    }

    private StructuredOutputConverter<?> getStructuredOutputConverter(Exchange exchange) {
        // Check if converter is provided via header (takes highest priority)
        StructuredOutputConverter<?> converter
                = exchange.getIn().getHeader(SpringAiChatConstants.OUTPUT_FORMAT, StructuredOutputConverter.class);

        if (converter != null) {
            return converter;
        }

        // Check configuration for pre-configured converter
        if (getEndpoint().getConfiguration().getStructuredOutputConverter() != null) {
            return getEndpoint().getConfiguration().getStructuredOutputConverter();
        }

        // Check if we should create a converter based on headers or configuration
        String outputFormat = exchange.getIn().getHeader(SpringAiChatConstants.OUTPUT_FORMAT, String.class);
        Class<?> outputClass = exchange.getIn().getHeader(SpringAiChatConstants.OUTPUT_CLASS, Class.class);

        // If not in headers, check configuration
        if (outputFormat == null) {
            outputFormat = getEndpoint().getConfiguration().getOutputFormat();
        }
        if (outputClass == null) {
            outputClass = getEndpoint().getConfiguration().getOutputClass();
        }

        if (outputFormat != null) {
            switch (outputFormat.toUpperCase()) {
                case "BEAN":
                    if (outputClass == null) {
                        throw new IllegalArgumentException(
                                "OUTPUT_CLASS header or configuration is required when OUTPUT_FORMAT is BEAN");
                    }
                    return new BeanOutputConverter<>(outputClass);
                case "MAP":
                    return new MapOutputConverter();
                case "LIST":
                    return new ListOutputConverter(new DefaultConversionService());
                default:
                    throw new IllegalArgumentException(
                            "Unsupported OUTPUT_FORMAT: " + outputFormat + ". Supported values: BEAN, MAP, LIST");
            }
        }

        return null;
    }

    /**
     * Process a chat request with structured output conversion.
     * <p>
     * This method executes the chat request and converts the AI model's response into a structured format using a
     * {@link StructuredOutputConverter}. The converter appends format instructions to the user message, guiding the
     * model to generate output in the desired format (e.g., JSON, XML, CSV).
     * </p>
     * <p>
     * The method performs the following steps:
     * </p>
     * <ol>
     * <li>Retrieves format instructions from the converter</li>
     * <li>Appends format instructions to the user message</li>
     * <li>Executes the chat request</li>
     * <li>Converts the raw response text using the converter</li>
     * <li>Sets the structured output as the message body</li>
     * <li>Populates response headers with both raw and structured output</li>
     * </ol>
     * <p>
     * Supported converters include:
     * </p>
     * <ul>
     * <li>{@link BeanOutputConverter} - Converts response to a Java bean</li>
     * <li>{@link MapOutputConverter} - Converts response to a Map</li>
     * <li>{@link ListOutputConverter} - Converts response to a List</li>
     * </ul>
     *
     * @param request   the configured chat client request
     * @param exchange  the Camel exchange
     * @param converter the structured output converter to use
     * @param <T>       the type of the structured output
     */
    private <T> void processStructuredOutputRequest(
            ChatClient.ChatClientRequestSpec request, Exchange exchange,
            StructuredOutputConverter<T> converter) {
        // Get format instructions from the converter
        String format = converter.getFormat();

        // Let Spring AI append the format instructions to the last user message, as entity(...) does, so the question
        // is kept (request.user(...) would replace the text of the user message)
        request.advisors(a -> a.param(ChatClientAttributes.OUTPUT_FORMAT.getKey(), format));

        ChatResponse response = callWithObservability(request, exchange);
        populateTokenUsage(response, exchange);
        // before the conversion, which fails for an answer that was cut: the finish reason tells why
        populateResponseMetadata(response, exchange);

        // Get the raw response text
        String responseText = response.getResult().getOutput().getText();

        // Convert the response using the converter
        T structuredOutput = converter.convert(responseText);

        // Set the structured output as the body
        exchange.getMessage().setBody(structuredOutput);

        // Also set headers
        exchange.getMessage().setHeader(SpringAiChatConstants.CHAT_RESPONSE, responseText);
        exchange.getMessage().setHeader(SpringAiChatConstants.STRUCTURED_OUTPUT, structuredOutput);
    }

    /**
     * Register tools from ai-tool routes based on configured tags
     *
     * Tools are registered via ChatOptions.toolCallbacks() which is the correct way to pass ToolCallback instances in
     * Spring AI. The tools() method expects objects with @Tool annotated methods, not ToolCallback instances.
     */
    private Set<String> searchableRouteToolNames(String tags) {
        if (tags == null || tags.isBlank()) {
            return Set.of();
        }
        AiToolRegistry registry = AiToolRegistry.getOrCreate(getEndpoint().getCamelContext());
        Set<String> names = new LinkedHashSet<>();
        for (String tag : AiToolParameterHelper.splitTags(tags)) {
            for (AiToolSpec spec : registry.getToolsByTag(tag)) {
                if (spec.isSearchable()) {
                    names.add(spec.getName());
                }
            }
        }
        return names;
    }

    private List<ToolCallback> getToolCallbacksForTags(String tags, Exchange callingExchange) {
        if (tags == null || tags.trim().isEmpty()) {
            LOG.debug("No tags configured, skipping tool discovery");
            return List.of();
        }

        // Discover tools from the unified AiToolRegistry
        List<ToolCallback> toolCallbacks = discoverAiRegistryTools(tags, callingExchange);

        if (!toolCallbacks.isEmpty()) {
            // Collect tool names for enhanced logging
            String toolNames = toolCallbacks.stream()
                    .map(callback -> callback.getToolDefinition().name())
                    .collect(Collectors.joining(", "));

            LOG.debug("Discovered {} unique tools for tags: {} - Tools: [{}]", toolCallbacks.size(), tags, toolNames);

            // Detailed logging for each tool
            for (ToolCallback callback : toolCallbacks) {
                LOG.debug("Tool found: {} - {} - Schema: {}", callback.getToolDefinition().name(),
                        callback.getToolDefinition().description(),
                        callback.getToolDefinition().inputSchema());
            }
        } else {
            LOG.warn("No tools found for tags: {}", tags);
        }

        return toolCallbacks;
    }

    /**
     * Resolve the configured tool names to {@link ToolCallback} instances.
     * <p>
     * Spring AI 2.0 removed {@code ChatClient.ChatClientRequestSpec.toolNames(String...)} and the Spring bean based
     * {@code SpringBeanToolCallbackResolver}, so the names are resolved here instead. Each name is looked up, in order,
     * against:
     * <ol>
     * <li>a {@link ToolCallbackResolver} bound in the Camel registry - Spring Boot applications get Spring AI's
     * auto-configured resolver, which covers {@link ToolCallback} and {@link ToolCallbackProvider} beans</li>
     * <li>the tool callbacks already available to this endpoint, i.e. the ones discovered from {@code tags} and the
     * ones configured via {@code toolCallbacks}, matched on their tool definition name</li>
     * <li>a {@link ToolCallback} bound in the Camel registry under that name</li>
     * </ol>
     *
     * @param  names                    the tool names to resolve
     * @param  availableByName          the callbacks already available to this endpoint, keyed by tool name
     * @return                          the resolved callbacks, never {@code null}
     * @throws IllegalArgumentException if a name cannot be resolved
     */
    private List<ToolCallback> resolveToolCallbacksByName(List<String> names, Map<String, ToolCallback> availableByName) {
        final ToolCallbackResolver resolver = getEndpoint().getCamelContext().getRegistry()
                .findSingleByType(ToolCallbackResolver.class);

        final List<ToolCallback> resolved = new ArrayList<>(names.size());
        for (String name : names) {
            ToolCallback callback = resolver != null ? resolver.resolve(name) : null;
            if (callback == null) {
                callback = availableByName.get(name);
            }
            if (callback == null) {
                callback = getEndpoint().getCamelContext().getRegistry().lookupByNameAndType(name, ToolCallback.class);
            }
            if (callback == null) {
                throw new IllegalArgumentException(
                        "Cannot resolve tool name '" + name + "'. Available tools: " + availableByName.keySet()
                                                   + ". Bind the tool as a ToolCallback in the registry, expose it via"
                                                   + " toolCallbacks, or discover it with tags.");
            }
            resolved.add(callback);
        }
        return resolved;
    }

    /**
     * Discover tools registered via {@code ai-tool:} consumer endpoints in the shared {@link AiToolRegistry}. Converts
     * each {@link AiToolSpec} to a Spring AI {@link ToolCallback} via {@link AiToolSpecToSpringAi}.
     */
    private List<ToolCallback> discoverAiRegistryTools(String tags, Exchange callingExchange) {
        final AiToolRegistry registry = AiToolRegistry.getOrCreate(getEndpoint().getCamelContext());
        final String[] tagArray = AiToolParameterHelper.splitTags(tags);

        final Set<AiToolSpec> uniqueSpecs = new LinkedHashSet<>();
        for (String tag : tagArray) {
            uniqueSpecs.addAll(registry.getToolsByTag(tag));
        }
        final List<ToolCallback> toolCallbacks = uniqueSpecs.stream()
                .map(spec -> AiToolSpecToSpringAi.toToolCallback(spec, callingExchange, areToolCallsObservedBySpringAi()))
                .collect(Collectors.toList());

        LOG.debug("Discovered {} tools from AiToolRegistry for tags: {}", toolCallbacks.size(), tags);
        return toolCallbacks;
    }

    /**
     * Format the RAG prompt using the configured template
     */
    private String formatRagPrompt(String context, String question) {
        String template = getEndpoint().getConfiguration().getRagTemplate();
        if (template == null || template.trim().isEmpty()) {
            // Fallback to default template if not configured
            template = "Context:\n{context}\n\nQuestion: {question}";
        }
        return template
                .replace("{context}", context)
                .replace("{question}", question);
    }

    /**
     * Check if QuestionAnswerAdvisor is configured (VectorStore is present)
     */
    private boolean isQuestionAnswerAdvisorConfigured() {
        return getEndpoint().getConfiguration().getVectorStore() != null;
    }

    /**
     * Build a SafeGuard advisor with the given configuration
     *
     * @param  sensitiveWords  comma-separated list of sensitive words
     * @param  failureResponse response to return when sensitive words are detected
     * @param  order           order of the advisor
     * @param  isPerRequest    whether this is a per-request advisor (affects logging)
     * @return                 SafeGuardAdvisor instance or null if sensitiveWords is null or empty
     */
    private SafeGuardAdvisor buildSafeguardAdvisor(
            String sensitiveWords, String failureResponse, Integer order, boolean isPerRequest) {
        List<String> wordList = parseSensitiveWords(sensitiveWords);
        if (wordList.isEmpty()) {
            return null;
        }

        SafeGuardAdvisor.Builder safeguardBuilder = SafeGuardAdvisor.builder();
        safeguardBuilder.sensitiveWords(wordList);

        // Set failure response if configured
        if (failureResponse != null && !failureResponse.trim().isEmpty()) {
            safeguardBuilder.failureResponse(failureResponse);
        }

        // Set order if configured
        if (order != null) {
            safeguardBuilder.order(order);
        }

        String logMessage = isPerRequest
                ? "Per-request SafeGuardAdvisor configured with {} sensitive words"
                : "SafeGuardAdvisor enabled with {} sensitive words";
        LOG.debug(logMessage, wordList.size());

        return safeguardBuilder.build();
    }

    private static List<String> parseSensitiveWords(String sensitiveWords) {
        if (sensitiveWords == null) {
            return List.of();
        }
        return Arrays.stream(sensitiveWords.split(","))
                .map(String::trim)
                .filter(s -> !s.isEmpty())
                .collect(Collectors.toList());
    }

    /**
     * Apply a text-only user message to the chat request.
     * <p>
     * This method configures the user message part of the chat request with the provided text content. It also applies
     * any user metadata from the exchange headers or endpoint configuration. User metadata can be used to pass
     * additional context or information that should be associated with the user message.
     * </p>
     *
     * @param request  the chat client request to configure
     * @param exchange the Camel exchange containing headers and configuration
     * @param text     the user message text content
     */
    private void applyUserMessageWithText(ChatClient.ChatClientRequestSpec request, Exchange exchange, String text) {
        Map<String, Object> userMetadata = getUserMetadata(exchange);
        request.user(u -> {
            u.text(text);
            if (userMetadata != null && !userMetadata.isEmpty()) {
                u.metadata(userMetadata);
            }
        });
    }

    /**
     * Apply a multimodal user message with media attachments to the chat request.
     * <p>
     * This method configures the user message part of the chat request with both text content and media attachments
     * (such as images, audio, or documents). This enables multimodal AI interactions where the model can process and
     * analyze visual or audio content alongside text. It also applies any user metadata from the exchange headers or
     * endpoint configuration.
     * </p>
     * <p>
     * Supported media types include:
     * </p>
     * <ul>
     * <li>Images: PNG, JPEG, GIF, WebP, BMP, TIFF, SVG</li>
     * <li>Audio: WAV, MP3, OGG, M4A, FLAC</li>
     * <li>Documents: PDF</li>
     * </ul>
     *
     * @param request  the chat client request to configure
     * @param exchange the Camel exchange containing headers and configuration
     * @param text     the user message text content (can be empty for media-only messages)
     * @param media    the list of media attachments to include with the message
     */
    private void applyUserMessageWithMedia(
            ChatClient.ChatClientRequestSpec request, Exchange exchange, String text, List<Media> media) {
        Map<String, Object> userMetadata = getUserMetadata(exchange);
        request.user(u -> {
            u.text(text).media(media.toArray(new Media[0]));
            if (userMetadata != null && !userMetadata.isEmpty()) {
                u.metadata(userMetadata);
            }
        });
    }

    /**
     * Execute the request with entity or structured output handling
     */
    private void executeRequest(ChatClient.ChatClientRequestSpec request, Exchange exchange) {
        // Check for entity class (takes precedence over structured output converter)
        Class<?> entityClass = getEntityClass(exchange);

        // Check for structured output converter
        StructuredOutputConverter<?> converter = getStructuredOutputConverter(exchange);

        // Execute based on entity class and structured output
        if (entityClass != null) {
            processEntityRequest(request, exchange, entityClass);
        } else if (converter != null) {
            processStructuredOutputRequest(request, exchange, converter);
        } else {
            ChatResponse response = callWithObservability(request, exchange);
            populateResponse(response, exchange);
        }
    }

    private ChatResponse callWithObservability(ChatClient.ChatClientRequestSpec request, Exchange exchange) {
        GenAiObservationContext observationContext = buildObservationContext(exchange);
        GenAiObservation observation = GenAiObservability.start(exchange, observationContext);
        try {
            ChatResponse response = request.call().chatResponse();
            recordObservationSuccess(observation, response, observationContext.requestModel());
            return response;
        } catch (RuntimeException e) {
            GenAiErrorSupport.apply(exchange, e);
            observation.recordError(e);
            throw e;
        } finally {
            observation.close();
        }
    }

    private void recordObservationSuccess(GenAiObservation observation, ChatResponse response, String requestModel) {
        Integer inputTokens = null;
        Integer outputTokens = null;
        String finishReason = null;
        String responseModel = requestModel;
        if (response.getMetadata() != null) {
            if (response.getMetadata().getUsage() != null) {
                var usage = response.getMetadata().getUsage();
                inputTokens = usage.getPromptTokens();
                outputTokens = usage.getCompletionTokens();
            }
            if (response.getMetadata().getModel() != null) {
                responseModel = response.getMetadata().getModel();
            }
        }
        if (response.getResult() != null && response.getResult().getMetadata() != null) {
            finishReason = response.getResult().getMetadata().getFinishReason();
        }
        observation.recordSuccess(GenAiUsage.of(inputTokens, outputTokens, finishReason, responseModel));
    }

    private GenAiObservationContext buildObservationContext(Exchange exchange) {
        Object modelSource = resolveObservabilityModelSource();
        String requestModel = GenAiModelResolver.resolveModelName(
                getEndpoint().getCamelContext().getClassResolver(), modelSource);
        return GenAiObservationContext.builder()
                .operationName(GenAiOperationName.CHAT)
                .system(GenAiModelResolver.resolveSystem(getEndpoint().getCamelContext().getClassResolver(), modelSource))
                .requestModel(requestModel)
                .componentScheme("spring-ai-chat")
                .conversationId(exchange.getMessage().getHeader(SpringAiChatConstants.CONVERSATION_ID))
                .tracedByFramework(isObservedBySpringAi())
                .build();
    }

    /**
     * Whether Spring AI traces the model calls itself.
     */
    private boolean isObservedBySpringAi() {
        Boolean observed = observedBySpringAi;
        if (observed == null) {
            observed = SpringAiTracing.isModelTraced(resolveObservabilityModelSource());
            observedBySpringAi = observed;
        }
        return observed;
    }

    /**
     * Whether Spring AI traces the tool calls itself, through the tool calling manager of the model.
     */
    private boolean areToolCallsObservedBySpringAi() {
        Boolean observed = toolCallsObservedBySpringAi;
        if (observed == null) {
            observed = SpringAiTracing.areToolCallsTraced(resolveObservabilityModelSource());
            toolCallsObservedBySpringAi = observed;
        }
        return observed;
    }

    private Object resolveObservabilityModelSource() {
        if (observabilityChatModel != null) {
            return observabilityChatModel;
        }
        ChatModel chatModel = getEndpoint().getConfiguration().getChatModel();
        if (chatModel != null) {
            return chatModel;
        }
        return chatClient;
    }

    /**
     * Attempts to read the backing {@link ChatModel} from Spring AI's internal {@code ChatClientRequestSpec}
     * implementation. This relies on a private {@code chatModel} field that is not part of the public Spring AI API and
     * may change between Spring AI releases.
     */
    private ChatModel extractChatModelFromClient(ChatClient client) {
        try {
            ChatClient.ChatClientRequestSpec requestSpec = client.prompt();
            var field = requestSpec.getClass().getDeclaredField("chatModel");
            field.setAccessible(true);
            return (ChatModel) field.get(requestSpec);
        } catch (ReflectiveOperationException e) {
            if (LOG.isDebugEnabled()) {
                LOG.debug("Could not extract ChatModel from ChatClient for observability: {}", e.getMessage());
            }
            return null;
        }
    }

    private void warnWhenObservabilityNeedsExplicitChatModel() {
        if (observabilityChatModel != null || !GenAiObservability.isEnabled(getEndpoint().getCamelContext())) {
            return;
        }
        if (!chatModelExtractionWarnLogged) {
            chatModelExtractionWarnLogged = true;
            LOG.warn(
                    "GenAI observability is enabled but ChatModel could not be resolved from the configured ChatClient. "
                     + "Spring AI does not expose the backing ChatModel publicly, so Camel reads a private field "
                     + "that may change between releases. Configure chatModel explicitly on the endpoint URI or "
                     + "component so gen_ai.system and gen_ai.request.model span attributes are populated.");
        }
    }

    /**
     * Builds the memory advisors, which are added to a request only when it has a conversation id. One memory is used:
     * sessionService, else chatMemory, else chatMemoryVectorStore. None is used when the advisors option has a memory
     * advisor of its own.
     *
     * @return the memory advisors, or {@code null} when no memory is configured
     */
    @SuppressWarnings({ "deprecation", "removal" })
    private List<Advisor> buildMemoryAdvisors() {
        SessionService sessionService = getEndpoint().getConfiguration().getSessionService();
        ChatMemory chatMemory = getEndpoint().getConfiguration().getChatMemory();
        VectorStore chatMemoryVectorStore = getEndpoint().getConfiguration().getChatMemoryVectorStore();
        int sessionMessageWindow = getEndpoint().getConfiguration().getSessionMessageWindow();
        if (sessionMessageWindow < 0) {
            throw new IllegalArgumentException(
                    "sessionMessageWindow must be 0 (the whole session) or more, but was " + sessionMessageWindow);
        }
        if (hasMemoryAdvisorInAdvisorsOption()) {
            // the advisors option is set explicitly, while sessionService and chatMemory are autowired in Spring Boot
            if (sessionService != null || chatMemory != null || chatMemoryVectorStore != null) {
                LOG.info("The advisors option has a memory advisor. Using it instead of sessionService, chatMemory "
                         + "and chatMemoryVectorStore.");
            }
            return null;
        }
        if (sessionService != null) {
            if (chatMemory != null) {
                // a ChatMemory bean is autowired in Spring Boot, so this is the common case once a SessionService exists
                LOG.info("Both sessionService and chatMemory are configured. Using session memory (sessionService).");
            }
            if (chatMemoryVectorStore != null) {
                LOG.warn("Both sessionService and chatMemoryVectorStore are configured. Using session memory "
                         + "(sessionService). Configure only one memory type.");
            }
            LOG.debug("Session memory available with sessionMessageWindow={} (activated per-request via conversationId "
                      + "header)",
                    sessionMessageWindow);
            SessionAdvisors.Builder builder = SessionAdvisors.builder(sessionService);
            if (sessionMessageWindow > 0) {
                // the default filter of the memory advisor, EventFilter.all(), with a window that keeps turns whole.
                // The advisor reads the active view with it, so a compacted session stays compacted
                EventFilter eventFilter = EventFilter.all().toBuilder().lastN(sessionMessageWindow).build();
                builder.memory(memory -> memory.eventFilter(eventFilter));
            }
            return builder.build();
        }
        if (chatMemory != null) {
            if (chatMemoryVectorStore != null) {
                LOG.warn("Both chatMemory and chatMemoryVectorStore are configured. Using MessageChatMemoryAdvisor "
                         + "(chatMemory). Configure only one memory type.");
            }
            LOG.debug("MessageChatMemoryAdvisor available (activated per-request via conversationId header)");
            return List.of(MessageChatMemoryAdvisor.builder(chatMemory).build());
        }
        if (chatMemoryVectorStore != null) {
            LOG.debug("VectorStoreChatMemoryAdvisor available with topK={}", getEndpoint().getConfiguration().getTopK());
            return List.of(VectorStoreChatMemoryAdvisor.builder(chatMemoryVectorStore)
                    .defaultTopK(getEndpoint().getConfiguration().getTopK())
                    .build());
        }
        return null;
    }

    /**
     * Whether the advisors option has a memory advisor, such as the session advisors with compaction. The advisors
     * option is used only when the component builds the ChatClient.
     */
    private boolean hasMemoryAdvisorInAdvisorsOption() {
        List<Advisor> advisors = getEndpoint().getConfiguration().getAdvisors();
        return getEndpoint().getConfiguration().getChatClient() == null
                && advisors != null && advisors.stream().anyMatch(MemoryAdvisor.class::isInstance);
    }

    /**
     * Build the list of default advisors based on endpoint configuration.
     * <p>
     * Advisors are Spring AI components that intercept and modify chat requests and responses. They enable features
     * like logging, memory, RAG (Retrieval-Augmented Generation), content filtering, and custom processing. Advisors
     * are executed in the order they are added to the list.
     * </p>
     * <p>
     * The following advisors may be added based on configuration:
     * </p>
     * <ol>
     * <li><strong>SimpleLoggerAdvisor</strong> - Always added first. Logs chat requests and responses for debugging and
     * monitoring purposes.</li>
     * <li><strong>SafeGuardAdvisor</strong> - Added if sensitive words are configured. Blocks requests or responses
     * containing configured sensitive words and returns a custom failure response.</li>
     * <li><strong>QuestionAnswerAdvisor</strong> - Added if VectorStore is configured. Implements RAG by automatically
     * retrieving relevant context from the vector store and augmenting the user's question with it.</li>
     * <li><strong>Custom Advisors</strong> - Any user-provided advisors from the endpoint configuration are added
     * last.</li>
     * </ol>
     * <p>
     * The memory advisors are not default advisors: {@link #buildMemoryAdvisors()} builds them, and they are added to a
     * request only when it has a conversation id.
     * </p>
     *
     * @return the list of configured advisors to be applied to the ChatClient
     */
    private List<Advisor> buildDefaultAdvisors() {
        List<Advisor> advisors = new ArrayList<>();

        // Always add SimpleLoggerAdvisor first
        advisors.add(new SimpleLoggerAdvisor());

        // Add SafeGuardAdvisor if configured
        safeguardAdvisor = buildSafeguardAdvisor(
                getEndpoint().getConfiguration().getSafeguardSensitiveWords(),
                getEndpoint().getConfiguration().getSafeguardFailureResponse(),
                getEndpoint().getConfiguration().getSafeguardOrder(),
                false);
        if (safeguardAdvisor != null) {
            advisors.add(safeguardAdvisor);
        }

        // Chat memory advisors are NOT added to defaults — they are added per-request
        // only when a conversationId header is present (see applyRequestOptions)

        // Add QuestionAnswerAdvisor if VectorStore is configured
        VectorStore vectorStore = getEndpoint().getConfiguration().getVectorStore();
        if (vectorStore != null) {
            advisors.add(QuestionAnswerAdvisor.builder(vectorStore)
                    .searchRequest(SearchRequest.builder()
                            .topK(getEndpoint().getConfiguration().getTopK())
                            .similarityThreshold(getEndpoint().getConfiguration().getSimilarityThreshold())
                            .build())
                    .build());
            LOG.debug("QuestionAnswerAdvisor enabled with topK={}, similarityThreshold={}",
                    getEndpoint().getConfiguration().getTopK(),
                    getEndpoint().getConfiguration().getSimilarityThreshold());
        }

        // Add StructuredOutputValidationAdvisor if configured
        if (getEndpoint().getConfiguration().isStructuredOutputValidation()) {
            Class<?> outputType = getEndpoint().getConfiguration().getOutputClass();
            if (outputType == null) {
                outputType = getEndpoint().getConfiguration().getEntityClass();
            }
            if (outputType != null) {
                advisors.add(StructuredOutputValidationAdvisor.builder()
                        .outputType(outputType)
                        .maxRepeatAttempts(getEndpoint().getConfiguration().getStructuredOutputValidationMaxAttempts())
                        .build());
                LOG.debug("StructuredOutputValidationAdvisor enabled with maxRepeatAttempts={} for type={}",
                        getEndpoint().getConfiguration().getStructuredOutputValidationMaxAttempts(),
                        outputType.getName());
            } else {
                LOG.warn("structuredOutputValidation is enabled but no outputClass or entityClass is configured. "
                         + "The advisor requires a type to validate against.");
            }
        }

        // Add custom advisors if configured
        List<Advisor> customAdvisors = getEndpoint().getConfiguration().getAdvisors();
        if (customAdvisors != null && !customAdvisors.isEmpty()) {
            advisors.addAll(customAdvisors);
            LOG.debug("Added {} custom advisors", customAdvisors.size());
        }

        LOG.debug("Built {} total advisors", advisors.size());
        return advisors;
    }
}
