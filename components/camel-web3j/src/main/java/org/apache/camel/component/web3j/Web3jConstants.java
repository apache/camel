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

import org.apache.camel.spi.Metadata;

public interface Web3jConstants {
    String WEB3_CLIENT_VERSION = "WEB3_CLIENT_VERSION";
    String WEB3_SHA3 = "WEB3_SHA3";
    String NET_VERSION = "NET_VERSION";
    String NET_LISTENING = "NET_LISTENING";
    String NET_PEER_COUNT = "NET_PEER_COUNT";
    String ETH_PROTOCOL_VERSION = "ETH_PROTOCOL_VERSION";
    String ETH_COINBASE = "ETH_COINBASE";
    String ETH_SYNCING = "ETH_SYNCING";
    String ETH_MINING = "ETH_MINING";
    /**
     * The ETH_HASHRATE operation. The ETH_HASHRATE constant is the name of the hashrate header of ETH_SUBMIT_HASHRATE,
     * whose value CamelWeb3jEthHashrate also selects this operation.
     */
    String ETH_HASHRATE_OPERATION = "ETH_HASHRATE";
    /**
     * The hash rate that ETH_SUBMIT_HASHRATE reports, as a hex string of 32 bytes. Overrides the hashrate option.
     */
    @Metadata(label = "producer", description = "The hash rate that ETH_SUBMIT_HASHRATE reports, as a hex string of 32 bytes. "
                                                + "Overrides the hashrate option.",
              javaType = "String")
    String ETH_HASHRATE = "CamelWeb3jEthHashrate";
    String ETH_GAS_PRICE = "ETH_GAS_PRICE";
    String ETH_ACCOUNTS = "ETH_ACCOUNTS";
    String ETH_BLOCK_NUMBER = "ETH_BLOCK_NUMBER";
    String ETH_GET_BALANCE = "ETH_GET_BALANCE";
    String ETH_GET_STORAGE_AT = "ETH_GET_STORAGE_AT";
    String ETH_GET_TRANSACTION_COUNT = "ETH_GET_TRANSACTION_COUNT";
    String ETH_GET_BLOCK_TRANSACTION_COUNT_BY_HASH = "ETH_GET_BLOCK_TRANSACTION_COUNT_BY_HASH";
    String ETH_GET_BLOCK_TRANSACTION_COUNT_BY_NUMBER = "ETH_GET_BLOCK_TRANSACTION_COUNT_BY_NUMBER";
    String ETH_GET_UNCLE_COUNT_BY_BLOCK_HASH = "ETH_GET_UNCLE_COUNT_BY_BLOCK_HASH";
    String ETH_GET_UNCLE_COUNT_BY_BLOCK_NUMBER = "ETH_GET_UNCLE_COUNT_BY_BLOCK_NUMBER";
    String ETH_GET_CODE = "ETH_GET_CODE";
    String ETH_SIGN = "ETH_SIGN";
    String ETH_SEND_TRANSACTION = "ETH_SEND_TRANSACTION";
    String ETH_SEND_RAW_TRANSACTION = "ETH_SEND_RAW_TRANSACTION";
    String ETH_CALL = "ETH_CALL";
    String ETH_ESTIMATE_GAS = "ETH_ESTIMATE_GAS";
    String ETH_GET_BLOCK_BY_HASH = "ETH_GET_BLOCK_BY_HASH";
    String ETH_GET_BLOCK_BY_NUMBER = "ETH_GET_BLOCK_BY_NUMBER";
    String ETH_GET_TRANSACTION_BY_HASH = "ETH_GET_TRANSACTION_BY_HASH";
    String ETH_GET_TRANSACTION_BY_BLOCK_HASH_AND_INDEX = "ETH_GET_TRANSACTION_BY_BLOCK_HASH_AND_INDEX";
    String ETH_GET_TRANSACTION_BY_BLOCK_NUMBER_AND_INDEX = "ETH_GET_TRANSACTION_BY_BLOCK_NUMBER_AND_INDEX";
    String ETH_GET_TRANSACTION_RECEIPT = "ETH_GET_TRANSACTION_RECEIPT";
    String ETH_GET_UNCLE_BY_BLOCK_HASH_AND_INDEX = "ETH_GET_UNCLE_BY_BLOCK_HASH_AND_INDEX";
    String ETH_GET_UNCLE_BY_BLOCK_NUMBER_AND_INDEX = "ETH_GET_UNCLE_BY_BLOCK_NUMBER_AND_INDEX";
    String ETH_GET_COMPILERS = "ETH_GET_COMPILERS";
    String ETH_COMPILE_LLL = "ETH_COMPILE_LLL";
    String ETH_COMPILE_SOLIDITY = "ETH_COMPILE_SOLIDITY";
    String ETH_COMPILE_SERPENT = "ETH_COMPILE_SERPENT";
    String ETH_NEW_FILTER = "ETH_NEW_FILTER";
    String ETH_NEW_BLOCK_FILTER = "ETH_NEW_BLOCK_FILTER";
    String ETH_NEW_PENDING_TRANSACTION_FILTER = "ETH_NEW_PENDING_TRANSACTION_FILTER";
    String ETH_UNINSTALL_FILTER = "ETH_UNINSTALL_FILTER";
    String ETH_GET_FILTER_CHANGES = "ETH_GET_FILTER_CHANGES";
    String ETH_GET_FILTER_LOGS = "ETH_GET_FILTER_LOGS";
    String ETH_GET_LOGS = "ETH_GET_LOGS";
    String ETH_GET_WORK = "ETH_GET_WORK";
    String ETH_SUBMIT_WORK = "ETH_SUBMIT_WORK";
    String ETH_SUBMIT_HASHRATE = "ETH_SUBMIT_HASHRATE";
    String DB_PUT_STRING = "DB_PUT_STRING";
    String DB_GET_STRING = "DB_GET_STRING";
    String DB_PUT_HEX = "DB_PUT_HEX";
    String DB_GET_HEX = "DB_GET_HEX";
    String SHH_VERSION = "SHH_VERSION";
    String SHH_POST = "SHH_POST";
    String SHH_NEW_IDENTITY = "SHH_NEW_IDENTITY";
    String SHH_HAS_IDENTITY = "SHH_HAS_IDENTITY";
    String SHH_NEW_GROUP = "SHH_NEW_GROUP";
    String SHH_ADD_TO_GROUP = "SHH_ADD_TO_GROUP";
    String SHH_NEW_FILTER = "SHH_NEW_FILTER";
    String SHH_UNINSTALL_FILTER = "SHH_UNINSTALL_FILTER";
    String SHH_GET_FILTER_CHANGES = "SHH_GET_FILTER_CHANGES";
    String SHH_GET_MESSAGES = "SHH_GET_MESSAGES";

    String QUORUM_ETH_SEND_TRANSACTION = "QUORUM_ETH_SEND_TRANSACTION";
    String QUORUM_NODE_INFO = "QUORUM_NODE_INFO";
    String QUORUM_GET_PRIVATE_PAYLOAD = "QUORUM_GET_PRIVATE_PAYLOAD";

    String ETH_LOG_OBSERVABLE = "ETH_LOG_OBSERVABLE";
    String ETH_BLOCK_HASH_OBSERVABLE = "ETH_BLOCK_HASH_OBSERVABLE";
    String ETH_PENDING_TRANSACTION_HASH_OBSERVABLE = "ETH_PENDING_TRANSACTION_HASH_OBSERVABLE";
    String TRANSACTION_OBSERVABLE = "TRANSACTION_OBSERVABLE";
    String PENDING_TRANSACTION_OBSERVABLE = "PENDING_TRANSACTION_OBSERVABLE";
    String BLOCK_OBSERVABLE = "BLOCK_OBSERVABLE";
    String REPLAY_BLOCKS_OBSERVABLE = "REPLAY_BLOCKS_OBSERVABLE";
    String REPLAY_TRANSACTIONS_OBSERVABLE = "REPLAY_TRANSACTIONS_OBSERVABLE";

    /**
     * The id of the JSON-RPC request. When not set, web3j chooses the id.
     */
    @Metadata(label = "producer", description = "The id of the JSON-RPC request. When not set, web3j chooses the id.",
              javaType = "Long")
    String ID = "CamelWeb3jId";
    /**
     * The operation to perform, such as ETH_GET_BALANCE. Overrides the operation option.
     */
    @Metadata(label = "producer",
              description = "The operation to perform, such as ETH_GET_BALANCE. Overrides the operation option.",
              javaType = "String")
    String OPERATION = "CamelWeb3jOperation";
    String TRANSACTION = "TRANSACTION";
    /**
     * The block that the operation reads the state at: a block number in decimal or in hex with the 0x prefix, or a
     * block tag: earliest, latest, pending, safe, finalized or accepted. Overrides the atBlock option.
     */
    @Metadata(label = "producer",
              description = "The block that the operation reads the state at: a block number in decimal or in hex "
                            + "with the 0x prefix, or a block tag: earliest, latest, pending, safe, finalized or "
                            + "accepted. Overrides the atBlock option.",
              javaType = "String")
    String AT_BLOCK = "CamelWeb3jAtBlock";
    /**
     * The address of the account or contract, or the Whisper identity for SHH_HAS_IDENTITY and SHH_ADD_TO_GROUP.
     * Overrides the address option.
     */
    @Metadata(label = "producer",
              description = "The address of the account or contract, or the Whisper identity for SHH_HAS_IDENTITY "
                            + "and SHH_ADD_TO_GROUP. Overrides the address option.",
              javaType = "String")
    String ADDRESS = "CamelWeb3jAddress";
    /**
     * The contract addresses whose logs ETH_NEW_FILTER and ETH_GET_LOGS filter on, as a List of String or a comma
     * separated String. Overrides the addresses option.
     */
    @Metadata(label = "producer",
              description = "The contract addresses whose logs ETH_NEW_FILTER and ETH_GET_LOGS filter on, as a "
                            + "List of String or a comma separated String. Overrides the addresses option.",
              javaType = "List<String>")
    String ADDRESSES = "CamelWeb3jAddresses";
    /**
     * The address that the transaction is sent from, or the Whisper identity of the sender for SHH_POST. Overrides the
     * fromAddress option.
     */
    @Metadata(label = "producer",
              description = "The address that the transaction is sent from, or the Whisper identity of the sender "
                            + "for SHH_POST. Overrides the fromAddress option.",
              javaType = "String")
    String FROM_ADDRESS = "CamelWeb3jFromAddress";
    /**
     * The address that the transaction is sent to, or the Whisper identity of the receiver for SHH_POST and
     * SHH_NEW_FILTER. Overrides the toAddress option.
     */
    @Metadata(label = "producer",
              description = "The address that the transaction is sent to, or the Whisper identity of the receiver "
                            + "for SHH_POST and SHH_NEW_FILTER. Overrides the toAddress option.",
              javaType = "String")
    String TO_ADDRESS = "CamelWeb3jToAddress";
    /**
     * The position (slot) in the storage of the contract that ETH_GET_STORAGE_AT reads. Overrides the position option.
     */
    @Metadata(label = "producer",
              description = "The position (slot) in the storage of the contract that ETH_GET_STORAGE_AT reads. "
                            + "Overrides the position option.",
              javaType = "String")
    String POSITION = "CamelWeb3jPosition";
    /**
     * The hash of the block. Overrides the blockHash option.
     */
    @Metadata(label = "producer", description = "The hash of the block. Overrides the blockHash option.",
              javaType = "String")
    String BLOCK_HASH = "CamelWeb3jBlockHash";
    /**
     * The hash of the transaction, for ETH_GET_TRANSACTION_BY_HASH and ETH_GET_TRANSACTION_RECEIPT. Overrides the
     * transactionHash option.
     */
    @Metadata(label = "producer", description = "The hash of the transaction, for ETH_GET_TRANSACTION_BY_HASH and "
                                                + "ETH_GET_TRANSACTION_RECEIPT. Overrides the transactionHash option.",
              javaType = "String")
    String TRANSACTION_HASH = "CamelWeb3jTransactionHash";
    /**
     * The data that ETH_SIGN signs, as a hex string. Overrides the sha3HashOfDataToSign option.
     */
    @Metadata(label = "producer",
              description = "The data that ETH_SIGN signs, as a hex string. Overrides the sha3HashOfDataToSign "
                            + "option.",
              javaType = "String")
    String SHA3_HASH_OF_DATA_TO_SIGN = "CamelWeb3jSha3HashOfDataToSign";
    /**
     * The signed transaction that ETH_SEND_RAW_TRANSACTION sends, RLP encoded as a hex string. Overrides the
     * signedTransactionData option.
     */
    @Metadata(label = "producer",
              description = "The signed transaction that ETH_SEND_RAW_TRANSACTION sends, RLP encoded as a hex "
                            + "string. Overrides the signedTransactionData option.",
              javaType = "String")
    String SIGNED_TRANSACTION_DATA = "CamelWeb3jSignedTransactionData";
    /**
     * Whether a block holds the full transaction objects (true) or only the hashes of its transactions (false).
     * Overrides the fullTransactionObjects option.
     */
    @Metadata(label = "producer",
              description = "Whether a block holds the full transaction objects (true) or only the hashes of its "
                            + "transactions (false). Overrides the fullTransactionObjects option.",
              javaType = "Boolean")
    String FULL_TRANSACTION_OBJECTS = "CamelWeb3jFullTransactionObjects";
    /**
     * The index of the transaction or the uncle in the block. Overrides the index option.
     */
    @Metadata(label = "producer",
              description = "The index of the transaction or the uncle in the block. Overrides the index option.",
              javaType = "String")
    String INDEX = "CamelWeb3jIndex";
    /**
     * The source code that ETH_COMPILE_LLL, ETH_COMPILE_SOLIDITY or ETH_COMPILE_SERPENT compiles. Overrides the
     * sourceCode option.
     */
    @Metadata(label = "producer",
              description = "The source code that ETH_COMPILE_LLL, ETH_COMPILE_SOLIDITY or ETH_COMPILE_SERPENT "
                            + "compiles. Overrides the sourceCode option.",
              javaType = "String")
    String SOURCE_CODE = "CamelWeb3jSourceCode";
    /**
     * The id of the filter. Overrides the filterId option.
     */
    @Metadata(label = "producer", description = "The id of the filter. Overrides the filterId option.",
              javaType = "java.math.BigInteger")
    String FILTER_ID = "CamelWeb3jFilterId";
    /**
     * The name of the local database of the node, for the DB_* operations. Overrides the databaseName option.
     */
    @Metadata(label = "producer",
              description = "The name of the local database of the node, for the DB_* operations. Overrides the "
                            + "databaseName option.",
              javaType = "String")
    String DATABASE_NAME = "CamelWeb3jDatabaseName";
    /**
     * The key in the local database of the node, for the DB_* operations. Overrides the keyName option.
     */
    @Metadata(label = "producer",
              description = "The key in the local database of the node, for the DB_* operations. Overrides the "
                            + "keyName option.",
              javaType = "String")
    String KEY_NAME = "CamelWeb3jKeyName";
    /**
     * The nonce of the transaction, as a number or a String in decimal or in hex with the 0x prefix, or for
     * ETH_SUBMIT_WORK the proof-of-work nonce found, as a hex string or a number (sent in hex). Overrides the nonce
     * option.
     */
    @Metadata(label = "producer",
              description = "The nonce of the transaction, as a number or a String in decimal or in hex with the 0x "
                            + "prefix, or for ETH_SUBMIT_WORK the proof-of-work nonce found, as a hex string or a "
                            + "number (sent in hex). Overrides the nonce option.",
              javaType = "java.math.BigInteger")
    String NONCE = "CamelWeb3jNonce";
    /**
     * The proof-of-work hash of the block header (256 bits), as a hex string, for ETH_SUBMIT_WORK. Overrides the
     * headerPowHash option.
     */
    @Metadata(label = "producer", description = "The proof-of-work hash of the block header (256 bits), as a hex string, for "
                                                + "ETH_SUBMIT_WORK. Overrides the headerPowHash option.",
              javaType = "String")
    String HEADER_POW_HASH = "CamelWeb3jHeaderPowHash";
    /**
     * The mix digest (256 bits), as a hex string, for ETH_SUBMIT_WORK. Overrides the mixDigest option.
     */
    @Metadata(label = "producer",
              description = "The mix digest (256 bits), as a hex string, for ETH_SUBMIT_WORK. Overrides the "
                            + "mixDigest option.",
              javaType = "String")
    String MIX_DIGEST = "CamelWeb3jMixDigest";
    /**
     * A random id of 32 bytes, as a hex string, that identifies the client in ETH_SUBMIT_HASHRATE. Overrides the
     * clientId option.
     */
    @Metadata(label = "producer", description = "A random id of 32 bytes, as a hex string, that identifies the client in "
                                                + "ETH_SUBMIT_HASHRATE. Overrides the clientId option.",
              javaType = "String")
    String CLIENT_ID = "CamelWeb3jClientId";
    /**
     * The price in wei of each unit of gas. Overrides the gasPrice option.
     */
    @Metadata(label = "producer", description = "The price in wei of each unit of gas. Overrides the gasPrice option.",
              javaType = "java.math.BigInteger")
    String GAS_PRICE = "CamelWeb3jGasPrice";
    /**
     * The maximum amount of gas that the transaction can use. Overrides the gasLimit option.
     */
    @Metadata(label = "producer",
              description = "The maximum amount of gas that the transaction can use. Overrides the gasLimit "
                            + "option.",
              javaType = "java.math.BigInteger")
    String GAS_LIMIT = "CamelWeb3jGasLimit";
    /**
     * The amount of wei that the transaction transfers. Overrides the value option.
     */
    @Metadata(label = "producer", description = "The amount of wei that the transaction transfers. Overrides the value option.",
              javaType = "java.math.BigInteger")
    String VALUE = "CamelWeb3jValue";
    /**
     * The data of the transaction, or the payload of the Whisper message for SHH_POST, as a hex string. SHH_NEW_FILTER
     * reads it as the Whisper identity when toAddress is not set, for compatibility. Overrides the data option.
     */
    @Metadata(label = "producer",
              description = "The data of the transaction, or the payload of the Whisper message for SHH_POST, as a "
                            + "hex string. SHH_NEW_FILTER reads it as the Whisper identity when toAddress is not set, "
                            + "for compatibility. Overrides the data option.",
              javaType = "String")
    String DATA = "CamelWeb3jData";
    /**
     * The first block of the range: a block number in decimal or in hex with the 0x prefix, or a block tag: earliest,
     * latest, pending, safe, finalized or accepted. Overrides the fromBlock option.
     */
    @Metadata(label = "producer",
              description = "The first block of the range: a block number in decimal or in hex with the 0x prefix, "
                            + "or a block tag: earliest, latest, pending, safe, finalized or accepted. Overrides the "
                            + "fromBlock option.",
              javaType = "String")
    String FROM_BLOCK = "CamelWeb3jFromBlock";
    /**
     * The last block of the range: a block number in decimal or in hex with the 0x prefix, or a block tag: earliest,
     * latest, pending, safe, finalized or accepted. Overrides the toBlock option.
     */
    @Metadata(label = "producer",
              description = "The last block of the range: a block number in decimal or in hex with the 0x prefix, "
                            + "or a block tag: earliest, latest, pending, safe, finalized or accepted. Overrides the "
                            + "toBlock option.",
              javaType = "String")
    String TO_BLOCK = "CamelWeb3jToBlock";
    /**
     * The topics, as a List of String: for ETH_NEW_FILTER, ETH_GET_LOGS and SHH_NEW_FILTER matched by position, where
     * an empty entry matches any topic, and for SHH_POST the topics of the Whisper message. A comma separated String is
     * accepted too. Overrides the topics option.
     */
    @Metadata(label = "producer",
              description = "The topics, as a List of String: for ETH_NEW_FILTER, ETH_GET_LOGS and SHH_NEW_FILTER "
                            + "matched by position, where an empty entry matches any topic, and for SHH_POST the "
                            + "topics of the Whisper message. A comma separated String is accepted too. Overrides "
                            + "the topics option.",
              javaType = "List<String>")
    String TOPICS = "CamelWeb3jTopics";
    /**
     * The priority of the Whisper message that SHH_POST sends. Overrides the priority option.
     */
    @Metadata(label = "producer",
              description = "The priority of the Whisper message that SHH_POST sends. Overrides the priority "
                            + "option.",
              javaType = "java.math.BigInteger")
    String PRIORITY = "CamelWeb3jPriority";
    /**
     * The time to live in seconds of the Whisper message that SHH_POST sends. Overrides the ttl option.
     */
    @Metadata(label = "producer",
              description = "The time to live in seconds of the Whisper message that SHH_POST sends. Overrides the "
                            + "ttl option.",
              javaType = "java.math.BigInteger")
    String TTL = "CamelWeb3jTtl";
    /**
     * The public keys of the Quorum nodes that receive the private transaction that QUORUM_ETH_SEND_TRANSACTION sends,
     * as a List of String or a comma separated String. Overrides the privateFor option.
     */
    @Metadata(label = "producer", description = "The public keys of the Quorum nodes that receive the private transaction that "
                                                + "QUORUM_ETH_SEND_TRANSACTION sends, as a List of String or a comma separated "
                                                + "String. Overrides the privateFor option.",
              javaType = "List<String>")
    String PRIVATE_FOR = "CamelWeb3jPrivateFor";
    /**
     * The public key of the Quorum node that sends the private transaction with QUORUM_ETH_SEND_TRANSACTION.
     */
    @Metadata(label = "producer", description = "The public key of the Quorum node that sends the private transaction with "
                                                + "QUORUM_ETH_SEND_TRANSACTION.",
              javaType = "String")
    String PRIVATE_FROM = "CamelWeb3jPrivateFrom";

    /**
     * The code of the JSON-RPC error that the node returned. The exchange then fails.
     */
    @Metadata(label = "producer",
              description = "The code of the JSON-RPC error that the node returned. The exchange then fails.",
              javaType = "int")
    String ERROR_CODE = "CamelWeb3jErrorCode";
    /**
     * The data of the JSON-RPC error that the node returned.
     */
    @Metadata(label = "producer", description = "The data of the JSON-RPC error that the node returned.",
              javaType = "String")
    String ERROR_DATA = "CamelWeb3jErrorData";
    /**
     * The message of the JSON-RPC error that the node returned.
     */
    @Metadata(label = "producer", description = "The message of the JSON-RPC error that the node returned.",
              javaType = "String")
    String ERROR_MESSAGE = "CamelWeb3jErrorMessage";

    /**
     * Set to done on the message that the consumer sends when the subscription completes.
     */
    @Metadata(label = "consumer",
              description = "Set to done on the message that the consumer sends when the subscription completes.",
              javaType = "String")
    String HEADER_STATUS = "CamelWeb3jStatus";
    /**
     * The operation of the subscription that completed, on the message with the CamelWeb3jStatus header set to done.
     */
    @Metadata(label = "consumer", description = "The operation of the subscription that completed, on the message with the "
                                                + "CamelWeb3jStatus header set to done.",
              javaType = "String")
    String HEADER_OPERATION = "CamelWeb3jHeaderOperation";
}
