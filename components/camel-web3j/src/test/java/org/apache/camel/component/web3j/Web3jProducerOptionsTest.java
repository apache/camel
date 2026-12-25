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
package org.apache.camel.component.web3j;

import java.math.BigInteger;
import java.util.List;

import org.apache.camel.BindToRegistry;
import org.apache.camel.Exchange;
import org.apache.camel.Produce;
import org.apache.camel.ProducerTemplate;
import org.apache.camel.builder.RouteBuilder;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;
import org.mockito.Mock;
import org.mockito.Mockito;
import org.web3j.protocol.core.DefaultBlockParameter;
import org.web3j.protocol.core.DefaultBlockParameterNumber;
import org.web3j.protocol.core.Request;
import org.web3j.protocol.core.Response;
import org.web3j.protocol.core.methods.request.EthFilter;
import org.web3j.protocol.core.methods.request.Filter;
import org.web3j.protocol.core.methods.request.ShhFilter;
import org.web3j.protocol.core.methods.request.ShhPost;
import org.web3j.protocol.core.methods.request.Transaction;
import org.web3j.protocol.core.methods.response.EthAccounts;
import org.web3j.protocol.core.methods.response.EthGetBalance;
import org.web3j.protocol.core.methods.response.EthHashrate;
import org.web3j.protocol.core.methods.response.EthLog;
import org.web3j.protocol.core.methods.response.EthProtocolVersion;
import org.web3j.protocol.core.methods.response.EthSendTransaction;
import org.web3j.protocol.core.methods.response.EthSubmitWork;
import org.web3j.protocol.core.methods.response.ShhNewFilter;
import org.web3j.quorum.Quorum;
import org.web3j.quorum.methods.request.PrivateTransaction;

import static org.apache.camel.component.web3j.Web3jConstants.OPERATION;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertSame;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;

/**
 * The options and headers of the producer that are not Strings: lists, block numbers, nonces, and the operation names.
 */
public class Web3jProducerOptionsTest extends Web3jMockTestSupport {

    @Mock
    @BindToRegistry("mockQuorum")
    protected Quorum mockQuorum;

    @Produce("direct:start")
    protected ProducerTemplate template;

    @Mock
    private Request request;

    @Override
    public boolean isUseAdviceWith() {
        return false;
    }

    @Test
    public void ethNewFilterUsesAddressesAndTopicsOptions() throws Exception {
        org.web3j.protocol.core.methods.response.EthFilter response
                = Mockito.mock(org.web3j.protocol.core.methods.response.EthFilter.class);
        Mockito.when(mockWeb3j.ethNewFilter(any())).thenReturn(request);
        Mockito.when(request.send()).thenReturn(response);
        Mockito.when(response.getFilterId()).thenReturn(BigInteger.ONE);

        template.sendBody("direct:filterOptions", null);

        ArgumentCaptor<EthFilter> captor = ArgumentCaptor.forClass(EthFilter.class);
        Mockito.verify(mockWeb3j).ethNewFilter(captor.capture());
        EthFilter filter = captor.getValue();
        assertEquals(List.of("0xaa", "0xbb"), filter.getAddress());
        assertEquals(List.of("0x01", "", "0x02"), topicValues(filter));
        assertEquals(BigInteger.valueOf(16), ((DefaultBlockParameterNumber) filter.getFromBlock()).getBlockNumber());
        assertEquals(BigInteger.valueOf(32), ((DefaultBlockParameterNumber) filter.getToBlock()).getBlockNumber());
    }

    @Test
    public void ethGetLogsUsesCommaSeparatedHeaders() throws Exception {
        EthLog response = Mockito.mock(EthLog.class);
        Mockito.when(mockWeb3j.ethGetLogs(any())).thenReturn(request);
        Mockito.when(request.send()).thenReturn(response);
        Mockito.when(response.getLogs()).thenReturn(List.of());

        Exchange exchange = createExchangeWithBodyAndHeader(null, OPERATION, Web3jConstants.ETH_GET_LOGS);
        exchange.getIn().setHeader(Web3jConstants.ADDRESSES, "0xcc,0xdd");
        exchange.getIn().setHeader(Web3jConstants.TOPICS, "0x03");
        template.send(exchange);

        ArgumentCaptor<EthFilter> captor = ArgumentCaptor.forClass(EthFilter.class);
        Mockito.verify(mockWeb3j).ethGetLogs(captor.capture());
        EthFilter filter = captor.getValue();
        assertEquals(List.of("0xcc", "0xdd"), filter.getAddress());
        assertEquals(List.of("0x03"), topicValues(filter));
    }

    @Test
    public void ethGetLogsUsesListHeaders() throws Exception {
        EthLog response = Mockito.mock(EthLog.class);
        Mockito.when(mockWeb3j.ethGetLogs(any())).thenReturn(request);
        Mockito.when(request.send()).thenReturn(response);
        Mockito.when(response.getLogs()).thenReturn(List.of());

        Exchange exchange = createExchangeWithBodyAndHeader(null, OPERATION, Web3jConstants.ETH_GET_LOGS);
        exchange.getIn().setHeader(Web3jConstants.ADDRESSES, List.of("0xee"));
        exchange.getIn().setHeader(Web3jConstants.TOPICS, List.of("0x04", "0x05"));
        template.send(exchange);

        ArgumentCaptor<EthFilter> captor = ArgumentCaptor.forClass(EthFilter.class);
        Mockito.verify(mockWeb3j).ethGetLogs(captor.capture());
        EthFilter filter = captor.getValue();
        assertEquals(List.of("0xee"), filter.getAddress());
        assertEquals(List.of("0x04", "0x05"), topicValues(filter));
    }

    @Test
    public void shhPostUsesCommaSeparatedTopicsHeader() throws Exception {
        org.web3j.protocol.core.methods.response.ShhPost response
                = Mockito.mock(org.web3j.protocol.core.methods.response.ShhPost.class);
        Mockito.when(mockWeb3j.shhPost(any())).thenReturn(request);
        Mockito.when(request.send()).thenReturn(response);
        Mockito.when(response.messageSent()).thenReturn(Boolean.TRUE);

        Exchange exchange = createExchangeWithBodyAndHeader(null, OPERATION, Web3jConstants.SHH_POST);
        exchange.getIn().setHeader(Web3jConstants.TOPICS, "0x06,0x07");
        template.send(exchange);

        ArgumentCaptor<ShhPost> captor = ArgumentCaptor.forClass(ShhPost.class);
        Mockito.verify(mockWeb3j).shhPost(captor.capture());
        assertEquals(List.of("0x06", "0x07"), captor.getValue().getTopics());
    }

    @Test
    public void shhNewFilterUsesToAddressAsIdentity() throws Exception {
        ShhNewFilter response = Mockito.mock(ShhNewFilter.class);
        Mockito.when(mockWeb3j.shhNewFilter(any())).thenReturn(request);
        Mockito.when(request.send()).thenReturn(response);
        Mockito.when(response.getFilterId()).thenReturn(BigInteger.ONE);

        Exchange exchange = createExchangeWithBodyAndHeader(null, OPERATION, Web3jConstants.SHH_NEW_FILTER);
        exchange.getIn().setHeader(Web3jConstants.TO_ADDRESS, "0xidentity");
        exchange.getIn().setHeader(Web3jConstants.DATA, "0xpayload");
        template.send(exchange);

        ArgumentCaptor<ShhFilter> captor = ArgumentCaptor.forClass(ShhFilter.class);
        Mockito.verify(mockWeb3j).shhNewFilter(captor.capture());
        assertEquals("0xidentity", captor.getValue().getTo());
    }

    @Test
    public void shhNewFilterStillReadsDataWithoutToAddress() throws Exception {
        ShhNewFilter response = Mockito.mock(ShhNewFilter.class);
        Mockito.when(mockWeb3j.shhNewFilter(any())).thenReturn(request);
        Mockito.when(request.send()).thenReturn(response);
        Mockito.when(response.getFilterId()).thenReturn(BigInteger.ONE);

        Exchange exchange = createExchangeWithBodyAndHeader(null, OPERATION, Web3jConstants.SHH_NEW_FILTER);
        exchange.getIn().setHeader(Web3jConstants.DATA, "0xidentity");
        template.send(exchange);

        ArgumentCaptor<ShhFilter> captor = ArgumentCaptor.forClass(ShhFilter.class);
        Mockito.verify(mockWeb3j).shhNewFilter(captor.capture());
        assertEquals("0xidentity", captor.getValue().getTo());
    }

    @Test
    public void ethHashrateOperation() throws Exception {
        EthHashrate response = Mockito.mock(EthHashrate.class);
        Mockito.when(mockWeb3j.ethHashrate()).thenReturn(request);
        Mockito.when(request.send()).thenReturn(response);
        Mockito.when(response.getHashrate()).thenReturn(BigInteger.TEN);

        assertEquals(BigInteger.TEN, template.requestBody("direct:hashrate", null, BigInteger.class));
        // the name of the hashrate header still selects the operation
        assertEquals(BigInteger.TEN,
                template.requestBodyAndHeader("direct:start", null, OPERATION, "CamelWeb3jEthHashrate", BigInteger.class));
        assertEquals(BigInteger.TEN,
                template.requestBodyAndHeader("direct:start", null, OPERATION, "ETH_HASHRATE", BigInteger.class));
    }

    @Test
    public void ethProtocolVersionOperation() throws Exception {
        EthProtocolVersion response = Mockito.mock(EthProtocolVersion.class);
        Mockito.when(mockWeb3j.ethProtocolVersion()).thenReturn(request);
        Mockito.when(request.send()).thenReturn(response);
        Mockito.when(response.getProtocolVersion()).thenReturn("65");

        assertEquals("65", template.requestBody("direct:protocolVersion", null, String.class));
        // the operation name of before
        assertEquals("65",
                template.requestBodyAndHeader("direct:start", null, OPERATION, "ethProtocolVersion", String.class));
    }

    @Test
    public void hexAtBlockHeader() throws Exception {
        EthGetBalance response = Mockito.mock(EthGetBalance.class);
        Mockito.when(mockWeb3j.ethGetBalance(any(), any())).thenReturn(request);
        Mockito.when(request.send()).thenReturn(response);
        Mockito.when(response.getBalance()).thenReturn(BigInteger.ONE);

        Exchange exchange = createExchangeWithBodyAndHeader(null, OPERATION, Web3jConstants.ETH_GET_BALANCE);
        exchange.getIn().setHeader(Web3jConstants.AT_BLOCK, "0x1F");
        template.send(exchange);

        ArgumentCaptor<DefaultBlockParameter> captor = ArgumentCaptor.forClass(DefaultBlockParameter.class);
        Mockito.verify(mockWeb3j).ethGetBalance(any(), captor.capture());
        assertEquals(BigInteger.valueOf(31), ((DefaultBlockParameterNumber) captor.getValue()).getBlockNumber());
    }

    @Test
    public void hexNonceOfTransaction() throws Exception {
        EthSendTransaction response = Mockito.mock(EthSendTransaction.class);
        Mockito.when(mockWeb3j.ethSendTransaction(any())).thenReturn(request);
        Mockito.when(request.send()).thenReturn(response);
        Mockito.when(response.getTransactionHash()).thenReturn("0xhash");

        Exchange exchange = createExchangeWithBodyAndHeader(null, OPERATION, Web3jConstants.ETH_SEND_TRANSACTION);
        exchange.getIn().setHeader(Web3jConstants.NONCE, "0x2a");
        template.send(exchange);

        ArgumentCaptor<Transaction> captor = ArgumentCaptor.forClass(Transaction.class);
        Mockito.verify(mockWeb3j).ethSendTransaction(captor.capture());
        assertEquals("0x2a", captor.getValue().getNonce());
    }

    @Test
    public void decimalNonceOfTransaction() throws Exception {
        EthSendTransaction response = Mockito.mock(EthSendTransaction.class);
        Mockito.when(mockWeb3j.ethSendTransaction(any())).thenReturn(request);
        Mockito.when(request.send()).thenReturn(response);
        Mockito.when(response.getTransactionHash()).thenReturn("0xhash");

        Exchange exchange = createExchangeWithBodyAndHeader(null, OPERATION, Web3jConstants.ETH_SEND_TRANSACTION);
        exchange.getIn().setHeader(Web3jConstants.NONCE, "42");
        template.send(exchange);

        ArgumentCaptor<Transaction> captor = ArgumentCaptor.forClass(Transaction.class);
        Mockito.verify(mockWeb3j).ethSendTransaction(captor.capture());
        assertEquals("0x2a", captor.getValue().getNonce());
    }

    @Test
    public void submitWorkSendsNumberNonceInHex() throws Exception {
        EthSubmitWork response = Mockito.mock(EthSubmitWork.class);
        Mockito.when(mockWeb3j.ethSubmitWork(any(), any(), any())).thenReturn(request);
        Mockito.when(request.send()).thenReturn(response);
        Mockito.when(response.solutionValid()).thenReturn(Boolean.TRUE);

        Exchange exchange = createExchangeWithBodyAndHeader(null, OPERATION, Web3jConstants.ETH_SUBMIT_WORK);
        exchange.getIn().setHeader(Web3jConstants.NONCE, BigInteger.valueOf(255));
        exchange.getIn().setHeader(Web3jConstants.HEADER_POW_HASH, "0xpow");
        exchange.getIn().setHeader(Web3jConstants.MIX_DIGEST, "0xmix");
        template.send(exchange);

        Mockito.verify(mockWeb3j).ethSubmitWork(eq("0x00000000000000ff"), eq("0xpow"), eq("0xmix"));
    }

    @Test
    public void submitWorkSendsStringNonceAsIs() throws Exception {
        EthSubmitWork response = Mockito.mock(EthSubmitWork.class);
        Mockito.when(mockWeb3j.ethSubmitWork(any(), any(), any())).thenReturn(request);
        Mockito.when(request.send()).thenReturn(response);
        Mockito.when(response.solutionValid()).thenReturn(Boolean.TRUE);

        Exchange exchange = createExchangeWithBodyAndHeader(null, OPERATION, Web3jConstants.ETH_SUBMIT_WORK);
        exchange.getIn().setHeader(Web3jConstants.NONCE, "0x0000000000000001");
        template.send(exchange);

        Mockito.verify(mockWeb3j).ethSubmitWork(eq("0x0000000000000001"), any(), any());
    }

    @Test
    public void ethAccountsErrorKeepsBody() throws Exception {
        EthAccounts response = Mockito.mock(EthAccounts.class);
        Mockito.when(mockWeb3j.ethAccounts()).thenReturn(request);
        Mockito.when(request.send()).thenReturn(response);
        Mockito.when(response.hasError()).thenReturn(true);
        Mockito.when(response.getError()).thenReturn(new Response.Error(-32000, "boom"));

        Object body = "original";
        Exchange exchange = createExchangeWithBodyAndHeader(body, OPERATION, Web3jConstants.ETH_ACCOUNTS);
        template.send(exchange);

        assertTrue(exchange.isFailed());
        assertSame(body, exchange.getMessage().getBody());
        assertEquals(-32000, exchange.getMessage().getHeader(Web3jConstants.ERROR_CODE));
    }

    @Test
    public void quorumPrivateForCommaSeparatedHeader() throws Exception {
        EthSendTransaction response = Mockito.mock(EthSendTransaction.class);
        Mockito.when(mockQuorum.ethSendTransaction(any())).thenReturn(request);
        Mockito.when(request.send()).thenReturn(response);
        Mockito.when(response.getTransactionHash()).thenReturn("0xhash");

        template.sendBodyAndHeader("direct:quorum", null, Web3jConstants.PRIVATE_FOR, "key1,key2");

        ArgumentCaptor<PrivateTransaction> captor = ArgumentCaptor.forClass(PrivateTransaction.class);
        Mockito.verify(mockQuorum).ethSendTransaction(captor.capture());
        assertEquals(List.of("key1", "key2"), captor.getValue().getPrivateFor());
    }

    @Test
    public void quorumPrivateForNotSet() throws Exception {
        EthSendTransaction response = Mockito.mock(EthSendTransaction.class);
        Mockito.when(mockQuorum.ethSendTransaction(any())).thenReturn(request);
        Mockito.when(request.send()).thenReturn(response);
        Mockito.when(response.getTransactionHash()).thenReturn("0xhash");

        template.sendBody("direct:quorum", null);

        ArgumentCaptor<PrivateTransaction> captor = ArgumentCaptor.forClass(PrivateTransaction.class);
        Mockito.verify(mockQuorum).ethSendTransaction(captor.capture());
        assertNull(captor.getValue().getPrivateFor());
    }

    private static List<String> topicValues(Filter<?> filter) {
        return filter.getTopics().stream()
                .map(topic -> topic.getValue() == null ? "" : String.valueOf(topic.getValue()))
                .toList();
    }

    @Override
    protected RouteBuilder createRouteBuilder() {
        return new RouteBuilder() {
            public void configure() {
                from("direct:start")
                        .to(getUrl() + "operation=" + Web3jConstants.WEB3_CLIENT_VERSION);
                from("direct:filterOptions")
                        .to(getUrl() + "operation=ETH_NEW_FILTER&addresses=0xaa,0xbb&topics=0x01,,0x02"
                            + "&fromBlock=0x10&toBlock=32");
                from("direct:hashrate")
                        .to(getUrl() + "operation=ETH_HASHRATE");
                from("direct:protocolVersion")
                        .to(getUrl() + "operation=ETH_PROTOCOL_VERSION");
                from("direct:quorum")
                        .to("web3j://http://127.0.0.1:8545?web3j=#mockQuorum&quorumAPI=true"
                            + "&operation=QUORUM_ETH_SEND_TRANSACTION");
            }
        };
    }
}
