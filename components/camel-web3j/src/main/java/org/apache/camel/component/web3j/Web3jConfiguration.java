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

import org.apache.camel.RuntimeCamelException;
import org.apache.camel.spi.UriParam;
import org.apache.camel.spi.UriParams;
import org.web3j.protocol.Web3j;

@UriParams
public class Web3jConfiguration implements Cloneable {

    @UriParam(label = "common", defaultValue = "transaction",
              description = "Operation to use. The producer needs an operation, set with this option or the "
                            + "CamelWeb3jOperation header. The consumer needs one of the observable operations: "
                            + "ETH_LOG_OBSERVABLE, ETH_BLOCK_HASH_OBSERVABLE, "
                            + "ETH_PENDING_TRANSACTION_HASH_OBSERVABLE, TRANSACTION_OBSERVABLE, "
                            + "PENDING_TRANSACTION_OBSERVABLE, BLOCK_OBSERVABLE, REPLAY_BLOCKS_OBSERVABLE or "
                            + "REPLAY_TRANSACTIONS_OBSERVABLE.")
    private String operation = Web3jConstants.TRANSACTION.toLowerCase(); // TODO: Make this an enum

    @UriParam(label = "common", defaultValue = "latest",
              description = "The first block of the range: a block number in decimal or in hex with the 0x prefix, "
                            + "or a block tag: earliest, latest, pending, safe, finalized or accepted. Used by the "
                            + "ETH_NEW_FILTER and ETH_GET_LOGS "
                            + "operations of the producer, and the ETH_LOG_OBSERVABLE, REPLAY_BLOCKS_OBSERVABLE and "
                            + "REPLAY_TRANSACTIONS_OBSERVABLE operations of the consumer.")
    private String fromBlock = "latest";

    @UriParam(label = "common", defaultValue = "latest",
              description = "The last block of the range: a block number in decimal or in hex with the 0x prefix, "
                            + "or a block tag: earliest, latest, pending, safe, finalized or accepted. Used by the "
                            + "ETH_NEW_FILTER and ETH_GET_LOGS "
                            + "operations of the producer, and the ETH_LOG_OBSERVABLE, REPLAY_BLOCKS_OBSERVABLE and "
                            + "REPLAY_TRANSACTIONS_OBSERVABLE operations of the consumer.")
    private String toBlock = "latest";

    @UriParam(label = "producer", defaultValue = "latest",
              description = "The block that the operation reads the state at: a block number in decimal or in "
                            + "hex with the 0x prefix, or a block tag: earliest, latest, pending, safe, finalized or "
                            + "accepted. Used by ETH_GET_BALANCE, "
                            + "ETH_GET_STORAGE_AT, ETH_GET_TRANSACTION_COUNT, ETH_GET_CODE, ETH_CALL, "
                            + "ETH_GET_BLOCK_BY_NUMBER, ETH_GET_BLOCK_TRANSACTION_COUNT_BY_NUMBER, "
                            + "ETH_GET_UNCLE_COUNT_BY_BLOCK_NUMBER, ETH_GET_TRANSACTION_BY_BLOCK_NUMBER_AND_INDEX and "
                            + "ETH_GET_UNCLE_BY_BLOCK_NUMBER_AND_INDEX.")
    private String atBlock = "latest";

    @UriParam(label = "common",
              description = "A comma separated list of the contract addresses whose logs the ETH_LOG_OBSERVABLE "
                            + "consumer receives, and that the ETH_NEW_FILTER and ETH_GET_LOGS operations of the "
                            + "producer filter on.")
    private String addresses;

    @UriParam(label = "producer",
              description = "The address of the account or contract, for ETH_GET_BALANCE, ETH_GET_STORAGE_AT, "
                            + "ETH_GET_TRANSACTION_COUNT, ETH_GET_CODE and ETH_SIGN, or the Whisper identity for "
                            + "SHH_HAS_IDENTITY and SHH_ADD_TO_GROUP.")
    private String address;

    @UriParam(label = "common", javaType = "java.lang.String",
              description = "A comma separated list of the log topics that the ETH_LOG_OBSERVABLE consumer filters on, "
                            + "matched by position: the first entry matches the first topic of a log, and so on, and an "
                            + "empty entry matches any topic at its position. Also the topics of the ETH_NEW_FILTER, "
                            + "ETH_GET_LOGS and SHH_NEW_FILTER operations of the producer, and the topics of the "
                            + "Whisper message that SHH_POST sends.")
    private String topics;

    @UriParam(label = "producer",
              description = "The position (slot) in the storage of the contract that ETH_GET_STORAGE_AT reads, as a "
                            + "decimal number.")
    private BigInteger position;

    @UriParam(label = "producer",
              description = "The hash of the block, for ETH_GET_BLOCK_BY_HASH, ETH_GET_BLOCK_TRANSACTION_COUNT_BY_HASH, "
                            + "ETH_GET_UNCLE_COUNT_BY_BLOCK_HASH, ETH_GET_TRANSACTION_BY_BLOCK_HASH_AND_INDEX and "
                            + "ETH_GET_UNCLE_BY_BLOCK_HASH_AND_INDEX.")
    private String blockHash;

    @UriParam(label = "producer",
              description = "The data that ETH_SIGN signs, as a hex string. The node signs it, with the Ethereum signed "
                            + "message prefix, with the key of the account in the address option.")
    private String sha3HashOfDataToSign;

    @UriParam(label = "producer",
              description = "The signed transaction that ETH_SEND_RAW_TRANSACTION sends, RLP encoded as a hex string: a "
                            + "message call or a contract creation.")
    private String signedTransactionData;

    @UriParam(label = "producer",
              description = "The index of the transaction or the uncle in the block, as a decimal number, for "
                            + "ETH_GET_TRANSACTION_BY_BLOCK_HASH_AND_INDEX, "
                            + "ETH_GET_TRANSACTION_BY_BLOCK_NUMBER_AND_INDEX, ETH_GET_UNCLE_BY_BLOCK_HASH_AND_INDEX and "
                            + "ETH_GET_UNCLE_BY_BLOCK_NUMBER_AND_INDEX.")
    private BigInteger index;

    @UriParam(label = "producer", description = "The id of the filter, as a decimal number, for ETH_UNINSTALL_FILTER, "
                                                + "ETH_GET_FILTER_CHANGES, ETH_GET_FILTER_LOGS, SHH_UNINSTALL_FILTER, SHH_GET_FILTER_CHANGES "
                                                + "and SHH_GET_MESSAGES.")
    private BigInteger filterId;

    @UriParam(label = "producer",
              description = "The name of the local database of the node, for the DB_PUT_STRING, DB_GET_STRING, "
                            + "DB_PUT_HEX and DB_GET_HEX operations.")
    private String databaseName;

    @UriParam(label = "producer",
              description = "The key in the local database of the node, for the DB_PUT_STRING, DB_GET_STRING, "
                            + "DB_PUT_HEX and DB_GET_HEX operations.")
    private String keyName;

    @UriParam(label = "producer", description = "The hash of the transaction, for ETH_GET_TRANSACTION_BY_HASH and "
                                                + "ETH_GET_TRANSACTION_RECEIPT.")
    private String transactionHash;

    @UriParam(label = "producer",
              description = "The source code that ETH_COMPILE_LLL, ETH_COMPILE_SOLIDITY or ETH_COMPILE_SERPENT "
                            + "compiles.")
    private String sourceCode;

    @UriParam(label = "producer",
              description = "The nonce. For ETH_SEND_TRANSACTION, ETH_CALL and QUORUM_ETH_SEND_TRANSACTION, the nonce "
                            + "of the transaction in decimal or in hex with the 0x prefix; when not set, the node "
                            + "chooses it. For "
                            + "ETH_SUBMIT_WORK, the proof-of-work nonce found (64 bits), as a hex string.")
    private String nonce;

    @UriParam(label = "producer", description = "The proof-of-work hash of the block header (256 bits), as a hex string, for "
                                                + "ETH_SUBMIT_WORK.")
    private String headerPowHash;

    @UriParam(label = "producer", description = "The mix digest (256 bits), as a hex string, for ETH_SUBMIT_WORK.")
    private String mixDigest;

    @UriParam(label = "producer", description = "The hash rate that ETH_SUBMIT_HASHRATE reports, as a hex string of 32 bytes.")
    private String hashrate;

    @UriParam(label = "producer", description = "A random id of 32 bytes, as a hex string, that identifies the client in "
                                                + "ETH_SUBMIT_HASHRATE.")
    private String clientId;

    @UriParam(label = "common",
              description = "The address that the transaction is sent from, for ETH_SEND_TRANSACTION, ETH_CALL, "
                            + "ETH_ESTIMATE_GAS and QUORUM_ETH_SEND_TRANSACTION, or the Whisper identity of the sender "
                            + "for SHH_POST.")
    private String fromAddress;

    @UriParam(label = "common",
              description = "The address that the transaction is sent to, for ETH_SEND_TRANSACTION, ETH_CALL, "
                            + "ETH_ESTIMATE_GAS and QUORUM_ETH_SEND_TRANSACTION (not set for a contract creation), or the "
                            + "Whisper identity of the receiver for SHH_POST and SHH_NEW_FILTER.")
    private String toAddress;

    @UriParam(label = "producer",
              description = "The price in wei of each unit of gas, for ETH_SEND_TRANSACTION and ETH_CALL. When not set, "
                            + "the node chooses it.")
    private BigInteger gasPrice;

    @UriParam(description = "The maximum amount of gas that the transaction can use, for ETH_SEND_TRANSACTION, ETH_CALL "
                            + "and QUORUM_ETH_SEND_TRANSACTION. When not set, the node chooses it.")
    private BigInteger gasLimit;

    @UriParam(label = "producer",
              description = "The amount of wei that the transaction transfers, for ETH_SEND_TRANSACTION, ETH_CALL and "
                            + "QUORUM_ETH_SEND_TRANSACTION.")
    private BigInteger value;

    @UriParam(label = "producer",
              description = "The data, as a hex string. For ETH_SEND_TRANSACTION, ETH_CALL, ETH_ESTIMATE_GAS and "
                            + "QUORUM_ETH_SEND_TRANSACTION, the data of the transaction: the compiled code of a contract "
                            + "to create, or the hash of the method signature and the encoded parameters of a contract "
                            + "call. For SHH_POST, the payload of the Whisper message. SHH_NEW_FILTER reads it as the "
                            + "Whisper identity when toAddress is not set, for compatibility.")
    private String data;

    @UriParam(label = "producer", description = "The priority of the Whisper message that SHH_POST sends.")
    private BigInteger priority;

    @UriParam(label = "producer", description = "The time to live in seconds of the Whisper message that SHH_POST sends.")
    private BigInteger ttl;

    @UriParam(label = "common",
              description = "The Web3j client to use, instead of the one that the endpoint builds from the node "
                            + "address. When set, the node address and the quorumAPI option are not used: set a Quorum "
                            + "client for the QUORUM_ETH_SEND_TRANSACTION, QUORUM_NODE_INFO and "
                            + "QUORUM_GET_PRIVATE_PAYLOAD operations.")
    private Web3j web3j;

    @UriParam(label = "common",
              description = "Whether a block holds the full transaction objects (true) or only the hashes of its "
                            + "transactions (false). For ETH_GET_BLOCK_BY_HASH and ETH_GET_BLOCK_BY_NUMBER, and the "
                            + "BLOCK_OBSERVABLE and REPLAY_BLOCKS_OBSERVABLE operations of the consumer.")
    private boolean fullTransactionObjects;

    @UriParam(label = "common", description = "Whether the endpoint builds a Quorum client instead of a Web3j client. The "
                                              + "QUORUM_ETH_SEND_TRANSACTION, QUORUM_NODE_INFO and QUORUM_GET_PRIVATE_PAYLOAD operations "
                                              + "need it. Not used when the web3j option is set.")
    private boolean quorumAPI;

    @UriParam(label = "common",
              description = "A comma separated list of the public keys of the Quorum nodes that receive the private "
                            + "transaction that QUORUM_ETH_SEND_TRANSACTION sends.")
    private String privateFor;

    public String getPrivateFor() {
        return privateFor;
    }

    public List<String> getPrivateForAsList() {
        if (privateFor != null) {
            return List.of(privateFor.split(","));
        } else {
            return null;
        }
    }

    /**
     * A comma separated list of the public keys of the Quorum nodes that receive the private transaction that
     * QUORUM_ETH_SEND_TRANSACTION sends.
     */
    public void setPrivateFor(String privateFor) {
        this.privateFor = privateFor;
    }

    public boolean isQuorumAPI() {
        return quorumAPI;
    }

    /**
     * Whether the endpoint builds a Quorum client instead of a Web3j client. The QUORUM_ETH_SEND_TRANSACTION,
     * QUORUM_NODE_INFO and QUORUM_GET_PRIVATE_PAYLOAD operations need it. Not used when the web3j option is set.
     */
    public void setQuorumAPI(boolean quorumAPI) {
        this.quorumAPI = quorumAPI;
    }

    public Web3j getWeb3j() {
        return web3j;
    }

    /**
     * The Web3j client to use, instead of the one that the endpoint builds from the node address. When set, the node
     * address and the quorumAPI option are not used: set a Quorum client for the QUORUM_ETH_SEND_TRANSACTION,
     * QUORUM_NODE_INFO and QUORUM_GET_PRIVATE_PAYLOAD operations.
     */
    public void setWeb3j(Web3j web3j) {
        this.web3j = web3j;
    }

    public BigInteger getPriority() {
        return priority;
    }

    /**
     * The priority of the Whisper message that SHH_POST sends.
     */
    public void setPriority(BigInteger priority) {
        this.priority = priority;
    }

    public BigInteger getTtl() {
        return ttl;
    }

    /**
     * The time to live in seconds of the Whisper message that SHH_POST sends.
     */
    public void setTtl(BigInteger ttl) {
        this.ttl = ttl;
    }

    public BigInteger getGasPrice() {
        return gasPrice;
    }

    /**
     * The price in wei of each unit of gas, for ETH_SEND_TRANSACTION and ETH_CALL. When not set, the node chooses it.
     */
    public void setGasPrice(BigInteger gasPrice) {
        this.gasPrice = gasPrice;
    }

    public BigInteger getGasLimit() {
        return gasLimit;
    }

    /**
     * The maximum amount of gas that the transaction can use, for ETH_SEND_TRANSACTION, ETH_CALL and
     * QUORUM_ETH_SEND_TRANSACTION. When not set, the node chooses it.
     */
    public void setGasLimit(BigInteger gasLimit) {
        this.gasLimit = gasLimit;
    }

    public BigInteger getValue() {
        return value;
    }

    /**
     * The amount of wei that the transaction transfers, for ETH_SEND_TRANSACTION, ETH_CALL and
     * QUORUM_ETH_SEND_TRANSACTION.
     */
    public void setValue(BigInteger value) {
        this.value = value;
    }

    public String getData() {
        return data;
    }

    /**
     * The data, as a hex string. For ETH_SEND_TRANSACTION, ETH_CALL, ETH_ESTIMATE_GAS and QUORUM_ETH_SEND_TRANSACTION,
     * the data of the transaction: the compiled code of a contract to create, or the hash of the method signature and
     * the encoded parameters of a contract call. For SHH_POST, the payload of the Whisper message. SHH_NEW_FILTER reads
     * it as the Whisper identity when toAddress is not set, for compatibility.
     */
    public void setData(String data) {
        this.data = data;
    }

    public String getFromAddress() {
        return fromAddress;
    }

    /**
     * The address that the transaction is sent from, for ETH_SEND_TRANSACTION, ETH_CALL, ETH_ESTIMATE_GAS and
     * QUORUM_ETH_SEND_TRANSACTION, or the Whisper identity of the sender for SHH_POST.
     */
    public void setFromAddress(String fromAddress) {
        this.fromAddress = fromAddress;
    }

    public String getToAddress() {
        return toAddress;
    }

    /**
     * The address that the transaction is sent to, for ETH_SEND_TRANSACTION, ETH_CALL, ETH_ESTIMATE_GAS and
     * QUORUM_ETH_SEND_TRANSACTION (not set for a contract creation), or the Whisper identity of the receiver for
     * SHH_POST and SHH_NEW_FILTER.
     */
    public void setToAddress(String toAddress) {
        this.toAddress = toAddress;
    }

    public String getClientId() {
        return clientId;
    }

    /**
     * A random id of 32 bytes, as a hex string, that identifies the client in ETH_SUBMIT_HASHRATE.
     */
    public void setClientId(String clientId) {
        this.clientId = clientId;
    }

    public String getHashrate() {
        return hashrate;
    }

    /**
     * The hash rate that ETH_SUBMIT_HASHRATE reports, as a hex string of 32 bytes.
     */
    public void setHashrate(String hashrate) {
        this.hashrate = hashrate;
    }

    public String getMixDigest() {
        return mixDigest;
    }

    /**
     * The mix digest (256 bits), as a hex string, for ETH_SUBMIT_WORK.
     */
    public void setMixDigest(String mixDigest) {
        this.mixDigest = mixDigest;
    }

    public String getHeaderPowHash() {
        return headerPowHash;
    }

    /**
     * The proof-of-work hash of the block header (256 bits), as a hex string, for ETH_SUBMIT_WORK.
     */
    public void setHeaderPowHash(String headerPowHash) {
        this.headerPowHash = headerPowHash;
    }

    public String getNonce() {
        return nonce;
    }

    /**
     * The nonce. For ETH_SEND_TRANSACTION, ETH_CALL and QUORUM_ETH_SEND_TRANSACTION, the nonce of the transaction in
     * decimal or in hex with the 0x prefix; when not set, the node chooses it. For ETH_SUBMIT_WORK, the proof-of-work
     * nonce found (64 bits), as a hex string.
     */
    public void setNonce(String nonce) {
        this.nonce = nonce;
    }

    public String getSourceCode() {
        return sourceCode;
    }

    /**
     * The source code that ETH_COMPILE_LLL, ETH_COMPILE_SOLIDITY or ETH_COMPILE_SERPENT compiles.
     */
    public void setSourceCode(String sourceCode) {
        this.sourceCode = sourceCode;
    }

    public String getTransactionHash() {
        return transactionHash;
    }

    /**
     * The hash of the transaction, for ETH_GET_TRANSACTION_BY_HASH and ETH_GET_TRANSACTION_RECEIPT.
     */
    public void setTransactionHash(String transactionHash) {
        this.transactionHash = transactionHash;
    }

    public String getDatabaseName() {
        return databaseName;
    }

    /**
     * The name of the local database of the node, for the DB_PUT_STRING, DB_GET_STRING, DB_PUT_HEX and DB_GET_HEX
     * operations.
     */
    public void setDatabaseName(String databaseName) {
        this.databaseName = databaseName;
    }

    public String getKeyName() {
        return keyName;
    }

    /**
     * The key in the local database of the node, for the DB_PUT_STRING, DB_GET_STRING, DB_PUT_HEX and DB_GET_HEX
     * operations.
     */
    public void setKeyName(String keyName) {
        this.keyName = keyName;
    }

    public BigInteger getFilterId() {
        return filterId;
    }

    /**
     * The id of the filter, as a decimal number, for ETH_UNINSTALL_FILTER, ETH_GET_FILTER_CHANGES, ETH_GET_FILTER_LOGS,
     * SHH_UNINSTALL_FILTER, SHH_GET_FILTER_CHANGES and SHH_GET_MESSAGES.
     */
    public void setFilterId(BigInteger filterId) {
        this.filterId = filterId;
    }

    public BigInteger getIndex() {
        return index;
    }

    /**
     * The index of the transaction or the uncle in the block, as a decimal number, for
     * ETH_GET_TRANSACTION_BY_BLOCK_HASH_AND_INDEX, ETH_GET_TRANSACTION_BY_BLOCK_NUMBER_AND_INDEX,
     * ETH_GET_UNCLE_BY_BLOCK_HASH_AND_INDEX and ETH_GET_UNCLE_BY_BLOCK_NUMBER_AND_INDEX.
     */
    public void setIndex(BigInteger index) {
        this.index = index;
    }

    public String getSignedTransactionData() {
        return signedTransactionData;
    }

    /**
     * The signed transaction that ETH_SEND_RAW_TRANSACTION sends, RLP encoded as a hex string: a message call or a
     * contract creation.
     */
    public void setSignedTransactionData(String signedTransactionData) {
        this.signedTransactionData = signedTransactionData;
    }

    public String getBlockHash() {
        return blockHash;
    }

    /**
     * The hash of the block, for ETH_GET_BLOCK_BY_HASH, ETH_GET_BLOCK_TRANSACTION_COUNT_BY_HASH,
     * ETH_GET_UNCLE_COUNT_BY_BLOCK_HASH, ETH_GET_TRANSACTION_BY_BLOCK_HASH_AND_INDEX and
     * ETH_GET_UNCLE_BY_BLOCK_HASH_AND_INDEX.
     */
    public void setBlockHash(String blockHash) {
        this.blockHash = blockHash;
    }

    public String getSha3HashOfDataToSign() {
        return sha3HashOfDataToSign;
    }

    /**
     * The data that ETH_SIGN signs, as a hex string. The node signs it, with the Ethereum signed message prefix, with
     * the key of the account in the address option.
     */
    public void setSha3HashOfDataToSign(String sha3HashOfDataToSign) {
        this.sha3HashOfDataToSign = sha3HashOfDataToSign;
    }

    public BigInteger getPosition() {
        return position;
    }

    /**
     * The position (slot) in the storage of the contract that ETH_GET_STORAGE_AT reads, as a decimal number.
     */
    public void setPosition(BigInteger position) {
        this.position = position;
    }

    public String getFromBlock() {
        return fromBlock;
    }

    /**
     * The first block of the range: a block number in decimal or in hex with the 0x prefix, or a block tag: earliest,
     * latest, pending, safe, finalized or accepted. Used by the ETH_NEW_FILTER and ETH_GET_LOGS operations of the
     * producer, and the ETH_LOG_OBSERVABLE, REPLAY_BLOCKS_OBSERVABLE and REPLAY_TRANSACTIONS_OBSERVABLE operations of
     * the consumer.
     */
    public void setFromBlock(String fromBlock) {
        this.fromBlock = fromBlock;
    }

    /**
     * The last block of the range: a block number in decimal or in hex with the 0x prefix, or a block tag: earliest,
     * latest, pending, safe, finalized or accepted. Used by the ETH_NEW_FILTER and ETH_GET_LOGS operations of the
     * producer, and the ETH_LOG_OBSERVABLE, REPLAY_BLOCKS_OBSERVABLE and REPLAY_TRANSACTIONS_OBSERVABLE operations of
     * the consumer.
     */
    public void setToBlock(String toBlock) {
        this.toBlock = toBlock;
    }

    public String getToBlock() {
        return toBlock;
    }

    public String getAtBlock() {
        return atBlock;
    }

    /**
     * The block that the operation reads the state at: a block number in decimal or in hex with the 0x prefix, or a
     * block tag: earliest, latest, pending, safe, finalized or accepted. Used by ETH_GET_BALANCE, ETH_GET_STORAGE_AT,
     * ETH_GET_TRANSACTION_COUNT, ETH_GET_CODE, ETH_CALL, ETH_GET_BLOCK_BY_NUMBER,
     * ETH_GET_BLOCK_TRANSACTION_COUNT_BY_NUMBER, ETH_GET_UNCLE_COUNT_BY_BLOCK_NUMBER,
     * ETH_GET_TRANSACTION_BY_BLOCK_NUMBER_AND_INDEX and ETH_GET_UNCLE_BY_BLOCK_NUMBER_AND_INDEX.
     */
    public void setAtBlock(String atBlock) {
        this.atBlock = atBlock;
    }

    public String getAddresses() {
        return addresses;
    }

    public List<String> getAddressesAsList() {
        if (addresses != null) {
            return List.of(addresses.split(","));
        } else {
            return null;
        }
    }

    /**
     * A comma separated list of the contract addresses whose logs the ETH_LOG_OBSERVABLE consumer receives, and that
     * the ETH_NEW_FILTER and ETH_GET_LOGS operations of the producer filter on.
     */
    public void setAddresses(String addresses) {
        this.addresses = addresses;
    }

    public String getTopics() {
        return topics;
    }

    public List<String> getTopicsAsList() {
        if (topics != null) {
            return List.of(topics.split(","));
        } else {
            return null;
        }
    }

    /**
     * A comma separated list of the log topics that the ETH_LOG_OBSERVABLE consumer filters on, matched by position:
     * the first entry matches the first topic of a log, and so on, and an empty entry matches any topic at its
     * position. Also the topics of the ETH_NEW_FILTER, ETH_GET_LOGS and SHH_NEW_FILTER operations of the producer, and
     * the topics of the Whisper message that SHH_POST sends.
     */
    public void setTopics(String topics) {
        this.topics = topics;
    }

    public String getAddress() {
        return address;
    }

    /**
     * The address of the account or contract, for ETH_GET_BALANCE, ETH_GET_STORAGE_AT, ETH_GET_TRANSACTION_COUNT,
     * ETH_GET_CODE and ETH_SIGN, or the Whisper identity for SHH_HAS_IDENTITY and SHH_ADD_TO_GROUP.
     */
    public void setAddress(String address) {
        this.address = address;
    }

    public boolean isFullTransactionObjects() {
        return fullTransactionObjects;
    }

    /**
     * Whether a block holds the full transaction objects (true) or only the hashes of its transactions (false). For
     * ETH_GET_BLOCK_BY_HASH and ETH_GET_BLOCK_BY_NUMBER, and the BLOCK_OBSERVABLE and REPLAY_BLOCKS_OBSERVABLE
     * operations of the consumer.
     */
    public void setFullTransactionObjects(boolean fullTransactionObjects) {
        this.fullTransactionObjects = fullTransactionObjects;
    }

    public String getOperation() {
        return operation;
    }

    /**
     * Operation to use. The producer needs an operation, set with this option or the CamelWeb3jOperation header. The
     * consumer needs one of the observable operations: ETH_LOG_OBSERVABLE, ETH_BLOCK_HASH_OBSERVABLE,
     * ETH_PENDING_TRANSACTION_HASH_OBSERVABLE, TRANSACTION_OBSERVABLE, PENDING_TRANSACTION_OBSERVABLE,
     * BLOCK_OBSERVABLE, REPLAY_BLOCKS_OBSERVABLE or REPLAY_TRANSACTIONS_OBSERVABLE.
     */
    public void setOperation(String operation) {
        this.operation = operation;
    }

    public String getOperationOrDefault() {
        return this.operation != null ? operation : Web3jConstants.TRANSACTION;
    }

    public Web3jConfiguration copy() {
        try {
            return (Web3jConfiguration) super.clone();
        } catch (CloneNotSupportedException e) {
            throw new RuntimeCamelException(e);
        }
    }
}
