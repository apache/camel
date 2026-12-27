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
package org.apache.camel.component.openai;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.Base64;
import java.util.List;
import java.util.concurrent.atomic.AtomicReference;

import com.openai.models.responses.Response;
import com.openai.models.responses.ResponseCreateParams;
import org.apache.camel.Exchange;
import org.apache.camel.builder.RouteBuilder;
import org.apache.camel.component.ai.tool.AiToolConstants;
import org.apache.camel.component.ai.tool.AiToolSearch;
import org.apache.camel.test.infra.openai.mock.OpenAIMock;
import org.apache.camel.test.junit6.CamelTestSupport;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.RegisterExtension;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.ObjectMapper;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

class OpenAIResponsesMockTest extends CamelTestSupport {

    private static final ObjectMapper OBJECT_MAPPER = new ObjectMapper();

    private final AtomicReference<String> toolConversationId = new AtomicReference<>();
    private final AtomicReference<String> toolCallId = new AtomicReference<>();

    @RegisterExtension
    public OpenAIMock openAIMock = new OpenAIMock().builder().when("hello-responses").replyWith("Hi from responses mock").end()
            .when("turn-two").replyWith("Second turn answer").end().when("json-responses").replyWith("{\"ok\":true}").end()
            .when("assert-previous-id").assertRequest(request -> {
                try {
                    JsonNode root = OBJECT_MAPPER.readTree(request);
                    assertThat(root.get("previous_response_id").asString()).isEqualTo("resp_prev_123");
                    assertThat(root.get("instructions").asString()).isEqualTo("You are helpful");
                } catch (Exception e) {
                    throw new RuntimeException(e);
                }
            }).replyWith("Acknowledged").end().when("tools-request").assertRequest(request -> {
                try {
                    assertThat(collectBuiltinToolTypesInRequest(request)).contains("web_search", "file_search");
                } catch (Exception e) {
                    throw new RuntimeException(e);
                }
            }).replyWith("Research done").end().when("hosted-mcp").replyWith("Docs found").end().when("approval-needed")
            .replyWithResponsesOutput("""
                    [{"type":"mcp_approval_request","id":"mcpr_1","server_label":"deepwiki",
                      "name":"ask_question","arguments":"{}"}]""").end().when("citations").replyWithResponsesOutput("""
                    [{"type":"message","id":"msg_1","role":"assistant","status":"completed",
                        "content":[{"type":"output_text","text":"Apache Camel is an integration framework.",
                        "annotations":[{"type":"url_citation","url":"https://camel.apache.org",
                            "title":"Apache Camel","start_index":0,"end_index":12}]}]}]""").end().when("search off")
            .replyWith("off").when("search on").replyWith("on").when("find weather").invokeTool(AiToolSearch.TOOL_NAME)
            .withParam("terms", Arrays.asList("weather")).invokeTool("get_weather").replyWith("Sunny in Rome").end()
            .when("Summarize this document").replyWith("A short report").end()
            .when("Describe this image").replyWith("A red pixel").end().when("weather-tool").invokeTool("get_weather")
            .withParam("city", "Rome").replyWith("It is sunny in Rome").end().when("order-tool").invokeTool("lookup_order")
            .withParam("id", "42").replyWith("Not expected, the tool returns directly").end().build();

    @Override
    protected RouteBuilder createRouteBuilder() {
        String base = openAIMock.getBaseUrl() + "/v1";
        return new RouteBuilder() {
            @Override
            public void configure() {
                from("direct:responses-basic")
                        .to("openai:responses?model=gpt-5&apiKey=dummy&baseUrl=" + base);

                from("direct:responses-system")
                        .to("openai:responses?model=gpt-5&apiKey=dummy&systemMessage=You are helpful&baseUrl=" + base);

                from("direct:responses-previous")
                        .to("openai:responses?model=gpt-5&apiKey=dummy&systemMessage=You are helpful&baseUrl=" + base);

                from("direct:responses-json")
                        .to("openai:responses?model=gpt-5&apiKey=dummy&baseUrl=" + base);

                from("direct:responses-tools")
                        .to("openai:responses?model=gpt-5&apiKey=dummy&builtinTools=web_search,file_search"
                            + "&fileSearchVectorStoreIds=vs_mock&baseUrl=" + base);

                from("direct:responses-store")
                        .to("openai:responses?model=gpt-5&apiKey=dummy&storeFullResponse=true&baseUrl=" + base);

                from("direct:responses-streaming")
                        .to("openai:responses?model=gpt-5&apiKey=dummy&streaming=true&baseUrl=" + base);

                from("direct:responses-memory")
                        .to("openai:responses?model=gpt-5&apiKey=dummy&conversationMemory=true&baseUrl=" + base)
                        .setBody(constant("turn-two"))
                        .to("openai:responses?model=gpt-5&apiKey=dummy&conversationMemory=true&baseUrl=" + base);

                from("ai-tool:get_weather?tags=responses-tools&description=Get the weather for a city"
                     + "&parameter.city=string&parameter.city.required=true&searchable=true")
                        .process(e -> {
                            toolConversationId.set(e.getMessage().getHeader(AiToolConstants.CONVERSATION_ID, String.class));
                            toolCallId.set(e.getMessage().getHeader(AiToolConstants.TOOL_CALL_ID, String.class));
                        })
                        .setBody(simple("Sunny in ${header.city}"));

                from("ai-tool:lookup_order?tags=responses-direct&description=Look up an order"
                     + "&parameter.id=string&parameter.id.required=true&returnDirect=true")
                        .setBody(simple("Order ${header.id} shipped"));

                from("direct:responses-route-tools")
                        .to("openai:responses?model=gpt-5&apiKey=dummy&tags=responses-tools&baseUrl=" + base);

                from("direct:responses-return-direct")
                        .to("openai:responses?model=gpt-5&apiKey=dummy&tags=responses-direct&baseUrl=" + base);

                from("direct:responses-manual-tools")
                        .to("openai:responses?model=gpt-5&apiKey=dummy&tags=responses-tools&autoToolExecution=false"
                            + "&baseUrl=" + base);

                from("direct:responses-background")
                        .to("openai:responses?model=gpt-5&apiKey=dummy&background=true&baseUrl=" + base);

                from("direct:responses-retrieve")
                        .to("openai:responses-retrieve?apiKey=dummy&baseUrl=" + base);

                from("direct:responses-cancel")
                        .to("openai:responses-cancel?apiKey=dummy&baseUrl=" + base);

                from("direct:responses-background-tools")
                        .to("openai:responses?model=gpt-5&apiKey=dummy&background=true&tags=responses-tools&baseUrl="
                            + base);

                from("direct:responses-one-tool-iteration")
                        .to("openai:responses?model=gpt-5&apiKey=dummy&tags=responses-tools&maxToolIterations=1"
                            + "&baseUrl=" + base);

                from("direct:responses-conversation-tools")
                        .to("openai:responses?model=gpt-5&apiKey=dummy&tags=responses-tools&conversationId=conv_123"
                            + "&baseUrl=" + base);
            }
        };
    }

    @Test
    void hostedMcpToolsSendEveryToolField() {
        OpenAIEndpoint endpoint = context.getEndpoint(responsesUri(), OpenAIEndpoint.class);
        endpoint.getConfiguration().setHostedMcpTools("""
                [{"server_label":"deepwiki","server_url":"https://mcp.deepwiki.com/mcp",
                  "require_approval":"never","allowed_tools":["ask_question"],
                  "headers":{"X-Api-Key":"secret"}}]""");

        Exchange result = template.request(endpoint, e -> e.getIn().setBody("hosted-mcp"));

        assertThat(result.getException()).isNull();
        JsonNode tool = openAIMock.getLastRequest().bodyAsJson().path("tools").path(0);
        assertThat(tool.path("type").asString()).isEqualTo("mcp");
        assertThat(tool.path("server_label").asString()).isEqualTo("deepwiki");
        assertThat(tool.path("server_url").asString()).isEqualTo("https://mcp.deepwiki.com/mcp");
        assertThat(tool.path("require_approval").asString()).isEqualTo("never");
        assertThat(tool.path("allowed_tools").toString()).isEqualTo("[\"ask_question\"]");
        assertThat(tool.path("headers").path("X-Api-Key").asString()).isEqualTo("secret");
    }

    @Test
    void hostedMcpToolsAcceptCamelCaseServerFields() {
        OpenAIEndpoint endpoint = context.getEndpoint(responsesUri(), OpenAIEndpoint.class);
        endpoint.getConfiguration().setHostedMcpTools("""
                [{"serverLabel":"deepwiki","serverUrl":"https://mcp.deepwiki.com/mcp","serverDescription":"Docs"}]""");

        Exchange result = template.request(endpoint, e -> e.getIn().setBody("hosted-mcp"));

        assertThat(result.getException()).isNull();
        JsonNode tool = openAIMock.getLastRequest().bodyAsJson().path("tools").path(0);
        assertThat(tool.path("server_label").asString()).isEqualTo("deepwiki");
        assertThat(tool.path("server_url").asString()).isEqualTo("https://mcp.deepwiki.com/mcp");
        assertThat(tool.path("server_description").asString()).isEqualTo("Docs");
    }

    @Test
    void pendingHostedMcpApprovalFailsTheExchange() {
        Exchange result = template.request("direct:responses-basic", e -> e.getIn().setBody("approval-needed"));

        assertThat(result.getException())
                .hasMessageContaining("deepwiki/ask_question")
                .hasMessageContaining("require_approval");
    }

    @Test
    void developerMessageIsSentBeforeTheUserInput() {
        Exchange result = template.request("direct:responses-basic", e -> {
            e.getIn().setBody("hello-responses");
            e.getIn().setHeader(OpenAIConstants.DEVELOPER_MESSAGE, "Answer in French");
        });

        assertThat(result.getException()).isNull();
        JsonNode input = openAIMock.getLastRequest().bodyAsJson().path("input");
        assertThat(input.path(0).path("role").asString()).isEqualTo("developer");
        assertThat(input.path(0).path("content").asString()).isEqualTo("Answer in French");
        assertThat(input.path(1).path("role").asString()).isEqualTo("user");
        assertThat(input.path(1).path("content").asString()).isEqualTo("hello-responses");
    }

    @Test
    void outputTextAnnotationsAreExposed() {
        Exchange result = template.request("direct:responses-basic", e -> e.getIn().setBody("citations"));

        assertThat(result.getException()).isNull();
        List<?> annotations = result.getMessage().getHeader(OpenAIConstants.RESPONSE_ANNOTATIONS, List.class);
        assertThat(annotations).singleElement().asString()
                .contains("type=url_citation")
                .contains("url=https://camel.apache.org");
    }

    @Test
    void pdfBodyIsSentAsInputFile() {
        byte[] pdf = { '%', 'P', 'D', 'F', '-', '1', '.', '4' };

        Exchange result = template.request("direct:responses-basic", e -> {
            e.getIn().setBody(pdf);
            e.getIn().setHeader(OpenAIConstants.MEDIA_TYPE, "application/pdf");
            e.getIn().setHeader(Exchange.FILE_NAME, "report.pdf");
            e.getIn().setHeader(OpenAIConstants.USER_MESSAGE, "Summarize this document");
        });

        assertThat(result.getException()).isNull();
        assertThat(result.getMessage().getBody(String.class)).isEqualTo("A short report");
        JsonNode file = openAIMock.getLastRequest().bodyAsJson().path("input").path(0).path("content").path(1);
        assertThat(file.path("type").asString()).isEqualTo("input_file");
        assertThat(file.path("filename").asString()).isEqualTo("report.pdf");
        assertThat(file.path("file_data").asString()).startsWith("data:application/pdf;base64,");
    }

    @Test
    void imageBodyIsSentAsInputImage() {
        byte[] png = { (byte) 0x89, 'P', 'N', 'G', '\r', '\n', 0x1a, '\n' };

        Exchange result = template.request("direct:responses-basic", e -> {
            e.getIn().setBody(png);
            e.getIn().setHeader(OpenAIConstants.MEDIA_TYPE, "image/png");
            e.getIn().setHeader(OpenAIConstants.USER_MESSAGE, "Describe this image");
        });

        assertThat(result.getException()).isNull();
        assertThat(result.getMessage().getBody(String.class)).isEqualTo("A red pixel");
        JsonNode image = openAIMock.getLastRequest().bodyAsJson().path("input").path(0).path("content").path(1);
        assertThat(image.path("type").asString()).isEqualTo("input_image");
        assertThat(image.path("detail").asString()).isEqualTo("auto");
        assertThat(image.path("image_url").asString())
                .isEqualTo("data:image/png;base64," + Base64.getEncoder().encodeToString(png));
    }

    @Test
    void conversationIdIsSent() {
        Exchange result = template.request("direct:responses-basic", e -> {
            e.getIn().setBody("hello-responses");
            e.getIn().setHeader(OpenAIConstants.CONVERSATION_ID, "conv_123");
        });

        assertThat(result.getException()).isNull();
        assertThat(openAIMock.getLastRequest().bodyAsJson().path("conversation").asString()).isEqualTo("conv_123");
    }

    @Test
    void conversationMemoryChainsResponsesWithPreviousResponseId() {
        Exchange result = template.request("direct:responses-memory", e -> e.getIn().setBody("hello-responses"));

        assertThat(result.getException()).isNull();
        assertThat(result.getMessage().getBody(String.class)).isEqualTo("Second turn answer");
        String lastResponseId = result.getMessage().getHeader(OpenAIConstants.RESPONSE_ID, String.class);
        assertThat(result.getProperty("CamelOpenAIConversationHistory", String.class)).isEqualTo(lastResponseId);

        var requests = openAIMock.getReceivedRequests();
        assertThat(requests).hasSize(2);
        assertThat(requests.get(0).bodyAsJson().has("previous_response_id")).isFalse();
        assertThat(requests.get(1).bodyAsJson().path("previous_response_id").asString())
                .startsWith("resp_")
                .isNotEqualTo(lastResponseId);
    }

    @Test
    void routeToolsRunInTheToolLoop() {
        Exchange result = template.request("direct:responses-route-tools", e -> e.getIn().setBody("weather-tool"));

        assertThat(result.getException()).isNull();
        assertThat(result.getMessage().getBody(String.class)).isEqualTo("It is sunny in Rome");
        assertThat(toolConversationId).hasNullValue();
        assertThat(toolCallId.get()).isNotBlank();
        assertThat(result.getMessage().getHeader(OpenAIConstants.TOOL_ITERATIONS, Integer.class)).isEqualTo(1);
        assertThat(result.getMessage().getHeader(OpenAIConstants.MCP_TOOL_CALLS, List.class)).containsExactly("get_weather");

        var requests = openAIMock.getReceivedRequests();
        assertThat(requests).hasSize(2);
        assertThat(requests.get(0).bodyAsJson().path("tools").path(0).path("name").asString()).isEqualTo("get_weather");
        JsonNode input = requests.get(1).bodyAsJson().path("input");
        JsonNode toolOutput = input.path(input.size() - 1);
        assertThat(toolOutput.path("type").asString()).isEqualTo("function_call_output");
        assertThat(toolOutput.path("output").asString()).isEqualTo("Sunny in Rome");
    }

    @Test
    void returnDirectRouteToolEndsTheToolLoop() {
        Exchange result = template.request("direct:responses-return-direct", e -> e.getIn().setBody("order-tool"));

        assertThat(result.getException()).isNull();
        assertThat(result.getMessage().getBody(String.class)).isEqualTo("Order 42 shipped");
        assertThat(result.getMessage().getHeader(OpenAIConstants.MCP_RETURN_DIRECT, Boolean.class)).isTrue();
        assertThat(openAIMock.getReceivedRequests()).hasSize(1);
    }

    @Test
    void functionCallsAreReturnedWhenAutoToolExecutionIsDisabled() {
        Exchange result = template.request("direct:responses-manual-tools", e -> e.getIn().setBody("weather-tool"));

        assertThat(result.getException()).isNull();
        assertThat(result.getMessage().getBody(List.class)).singleElement().asString().contains("get_weather");
        assertThat(openAIMock.getReceivedRequests()).hasSize(1);
    }

    @Test
    void backgroundResponseIsQueued() {
        Exchange result = template.request("direct:responses-background", e -> e.getIn().setBody("hello-responses"));

        assertThat(result.getException()).isNull();
        assertThat(result.getMessage().getBody(String.class)).isEmpty();
        assertThat(result.getMessage().getHeader(OpenAIConstants.RESPONSE_STATUS, String.class)).isEqualTo("queued");
        JsonNode request = openAIMock.getLastRequest().bodyAsJson();
        assertThat(request.path("background").asBoolean()).isTrue();
        assertThat(request.path("store").asBoolean()).isTrue();
    }

    @Test
    void backgroundCannotRunTheToolLoop() {
        Exchange result = template.request("direct:responses-background-tools", e -> e.getIn().setBody("weather-tool"));

        assertThat(result.getException())
                .isInstanceOf(IllegalArgumentException.class)
                .hasMessageContaining("background cannot be combined with automatic tool execution");
        assertThat(openAIMock.getReceivedRequests()).isEmpty();
    }

    @Test
    void backgroundResponseCanBeRetrieved() {
        Exchange queued = template.request("direct:responses-background", e -> e.getIn().setBody("hello-responses"));
        String id = queued.getMessage().getHeader(OpenAIConstants.RESPONSE_ID, String.class);

        Exchange retrieved = template.request("direct:responses-retrieve",
                e -> e.getIn().setHeader(OpenAIConstants.RESPONSE_ID, id));

        assertThat(retrieved.getException()).isNull();
        assertThat(retrieved.getMessage().getBody(String.class)).isEqualTo("Hi from responses mock");
        assertThat(retrieved.getMessage().getHeader(OpenAIConstants.RESPONSE_STATUS, String.class)).isEqualTo("completed");
        assertThat(openAIMock.getLastRequest().method()).isEqualTo("GET");
        assertThat(openAIMock.getLastRequest().path()).isEqualTo("/v1/responses/" + id);
    }

    @Test
    void backgroundResponseCanBeCancelled() {
        Exchange queued = template.request("direct:responses-background", e -> e.getIn().setBody("hello-responses"));
        String id = queued.getMessage().getHeader(OpenAIConstants.RESPONSE_ID, String.class);

        Exchange cancelled = template.request("direct:responses-cancel",
                e -> e.getIn().setHeader(OpenAIConstants.RESPONSE_ID, id));

        assertThat(cancelled.getException()).isNull();
        assertThat(cancelled.getMessage().getHeader(OpenAIConstants.RESPONSE_STATUS, String.class)).isEqualTo("cancelled");
        assertThat(openAIMock.getLastRequest().path()).isEqualTo("/v1/responses/" + id + "/cancel");
    }

    @Test
    void retrieveRequiresTheResponseId() {
        Exchange result = template.request("direct:responses-retrieve", e -> e.getIn().setBody("no id"));

        assertThat(result.getException())
                .isInstanceOf(IllegalArgumentException.class)
                .hasMessageContaining(OpenAIConstants.RESPONSE_ID);
    }

    @Test
    void toolLoopInAStoredConversationOnlySendsNewItems() {
        Exchange result = template.request("direct:responses-conversation-tools", e -> e.getIn().setBody("weather-tool"));

        assertThat(result.getException()).isNull();
        assertThat(result.getMessage().getBody(String.class)).isEqualTo("It is sunny in Rome");

        var requests = openAIMock.getReceivedRequests();
        assertThat(requests).hasSize(2);
        assertThat(requests.get(0).bodyAsJson().path("conversation").asString()).isEqualTo("conv_123");
        assertThat(toolConversationId).hasValue("conv_123");
        assertThat(toolCallId.get()).isNotBlank();
        JsonNode followUp = requests.get(1).bodyAsJson();
        assertThat(followUp.path("conversation").asString()).isEqualTo("conv_123");
        // the server already stored the user input and the function calls, so only the tool result is sent
        assertThat(followUp.path("input")).hasSize(1);
        assertThat(followUp.path("input").path(0).path("type").asString()).isEqualTo("function_call_output");
        assertThat(followUp.path("input").path(0).path("output").asString()).isEqualTo("Sunny in Rome");
    }

    @ParameterizedTest
    @ValueSource(strings = { "direct:responses-route-tools", "direct:responses-conversation-tools" })
    void propagatesTheConversationIdFromTheHeader(String route) {
        Exchange result = template.request(route, e -> {
            e.getIn().setBody("weather-tool");
            e.getIn().setHeader(OpenAIConstants.CONVERSATION_ID, "conv_header");
        });

        assertThat(result.getException()).isNull();
        assertThat(toolConversationId).hasValue("conv_header");
        assertThat(toolCallId.get()).isNotBlank();
        assertThat(openAIMock.getReceivedRequests())
                .allSatisfy(
                        request -> assertThat(request.bodyAsJson().path("conversation").asString()).isEqualTo("conv_header"));
    }

    @Test
    void maxToolIterationsLimitsModelCallsAsChatCompletionDoes() {
        Exchange result = template.request("direct:responses-one-tool-iteration", e -> e.getIn().setBody("weather-tool"));

        assertThat(result.getException())
                .isInstanceOf(IllegalStateException.class)
                .hasMessageContaining("Max tool iterations (1) exceeded");
        assertThat(openAIMock.getReceivedRequests()).hasSize(1);
    }

    private String responsesUri() {
        return "openai:responses?model=gpt-5&apiKey=dummy&baseUrl=" + openAIMock.getBaseUrl() + "/v1";
    }

    @Test
    void basicResponsesReturnsMockedTextAndHeaders() {
        Exchange result = template.request("direct:responses-basic", e -> e.getIn().setBody("hello-responses"));
        assertThat(result.getException()).isNull();
        assertThat(result.getMessage().getBody(String.class)).isEqualTo("Hi from responses mock");
        assertThat(result.getMessage().getHeader(OpenAIConstants.RESPONSE_ID, String.class)).startsWith("resp_");
        assertThat(result.getMessage().getHeader(OpenAIConstants.RESPONSE_MODEL, String.class)).isEqualTo("openai-mock");
        assertThat(result.getMessage().getHeader(OpenAIConstants.PROMPT_TOKENS, Long.class)).isEqualTo(10L);
        assertThat(result.getMessage().getHeader(OpenAIConstants.COMPLETION_TOKENS, Long.class)).isEqualTo(5L);
        assertThat(result.getMessage().getHeader(OpenAIConstants.TOTAL_TOKENS, Long.class)).isEqualTo(15L);
    }

    @Test
    void instructionsFromSystemMessageAreSent() {
        Exchange result = template.request("direct:responses-previous", e -> {
            e.getIn().setBody("assert-previous-id");
            e.getIn().setHeader(OpenAIConstants.PREVIOUS_RESPONSE_ID, "resp_prev_123");
        });
        assertThat(result.getException()).isNull();
        assertThat(result.getMessage().getBody(String.class)).isEqualTo("Acknowledged");
    }

    @Test
    void jsonSchemaStructuredOutputReturnsJsonBody() {
        Exchange result = template.request("direct:responses-json", e -> {
            e.getIn().setBody("json-responses");
            e.getIn().setHeader(OpenAIConstants.JSON_SCHEMA,
                    "{\"type\":\"object\",\"properties\":{\"ok\":{\"type\":\"boolean\"}}}");
        });
        assertThat(result.getException()).isNull();
        assertThat(result.getMessage().getBody(String.class)).isEqualTo("{\"ok\":true}");
    }

    @Test
    void builtinToolsAreIncludedInRequest() {
        Exchange result = template.request("direct:responses-tools", e -> e.getIn().setBody("tools-request"));
        assertThat(result.getException()).isNull();
        assertThat(result.getMessage().getBody(String.class)).isEqualTo("Research done");
    }

    @Test
    void storeFullResponseStoresResponsesObject() {
        Exchange result = template.request("direct:responses-store", e -> e.getIn().setBody("hello-responses"));
        assertThat(result.getException()).isNull();
        assertThat(result.getProperty(OpenAIConstants.RESPONSES_RESPONSE, Response.class)).isNotNull();
    }

    @Test
    void streamingIsRejectedForResponsesOperation() {
        Exchange result = template.request("direct:responses-streaming", e -> e.getIn().setBody("hello-responses"));
        assertThat(result.getException()).isInstanceOf(IllegalArgumentException.class)
                .hasMessageContaining("Streaming is not supported");
    }

    @Test
    void hostedMcpToolsInvalidJsonFailsFast() {
        assertThatThrownBy(() -> OpenAIResponsesSupport.applyHostedMcpTools(
                ResponseCreateParams.builder(), "not-json"))
                .isInstanceOf(Exception.class);
    }

    @Test
    void toolSearchOffSendsSearchableTools() {
        Exchange result = template.request(
                responsesUri() + "&autoToolExecution=true&tags=responses-tools",
                e -> e.getIn().setBody("weather-tool"));

        assertThat(result.getException()).isNull();
        assertThat(result.getMessage().getBody(String.class)).isEqualTo("It is sunny in Rome");

        var requests = openAIMock.getReceivedRequests();
        assertThat(requests).hasSize(2);

        JsonNode initialTools = requests.get(0).bodyAsJson().path("tools");
        assertThat(toolNames(initialTools)).contains("get_weather");

        JsonNode followUpInput = requests.get(1).bodyAsJson().path("input");
        assertThat(followUpInput.toString()).contains("Sunny in Rome");
    }

    @Test
    void toolSearchOnOmitsSearchableToolsUntilTheyAreFound() {
        Exchange result = template.request(
                responsesUri() + "&autoToolExecution=true&toolSearch=true&tags=responses-tools",
                e -> e.getIn().setBody("find weather"));

        assertThat(result.getException()).isNull();

        var requests = openAIMock.getReceivedRequests();
        assertThat(requests).isNotEmpty();

        JsonNode initialTools = requests.get(0).bodyAsJson().path("tools");
        assertThat(toolNames(initialTools)).contains(AiToolSearch.TOOL_NAME);
        assertThat(toolNames(initialTools)).doesNotContain("get_weather");

        // Once discovery runs, the next model request should expose the discovered function.
        assertThat(requests).hasSizeGreaterThanOrEqualTo(2);
        JsonNode followUpTools = requests.get(1).bodyAsJson().path("tools");
        assertThat(toolNames(followUpTools)).contains("get_weather");
    }

    @Test
    void searchThenCallsTheOriginalHandler() {
        Exchange result = template.request(
                responsesUri() + "&autoToolExecution=true&toolSearch=true&tags=responses-tools",
                e -> e.getIn().setBody("find weather"));

        assertThat(result.getException()).isNull();
        assertThat(result.getMessage().getBody(String.class)).isEqualTo("Sunny in Rome");
        assertThat(result.getMessage().getHeader(OpenAIConstants.TOOL_ITERATIONS, Integer.class))
                .isGreaterThanOrEqualTo(1);
        assertThat(result.getMessage().getHeader(OpenAIConstants.MCP_TOOL_CALLS, List.class))
                .contains("get_weather");

        var requests = openAIMock.getReceivedRequests();
        assertThat(requests).hasSizeGreaterThanOrEqualTo(2);

        JsonNode initialTools = requests.get(0).bodyAsJson().path("tools");
        assertThat(toolNames(initialTools)).contains(AiToolSearch.TOOL_NAME);
        assertThat(toolNames(initialTools)).doesNotContain("get_weather");

        JsonNode followUpTools = requests.get(1).bodyAsJson().path("tools");
        assertThat(toolNames(followUpTools)).contains("get_weather");
    }

    private static List<String> toolNames(JsonNode tools) {
        List<String> names = new ArrayList<>();
        if (tools.isArray()) {
            for (JsonNode tool : tools) {
                if ("function".equals(tool.path("type").asString())) {
                    names.add(tool.path("name").asString());
                }
            }
        }
        return names;
    }

    private static List<String> collectBuiltinToolTypesInRequest(String requestBody) throws Exception {
        List<String> types = new ArrayList<>();
        JsonNode root = OBJECT_MAPPER.readTree(requestBody);
        JsonNode tools = root.get("tools");
        if (tools != null && tools.isArray()) {
            for (JsonNode tool : tools) {
                if (tool.has("type")) {
                    types.add(tool.get("type").asString());
                }
            }
        }
        return types;
    }
}
