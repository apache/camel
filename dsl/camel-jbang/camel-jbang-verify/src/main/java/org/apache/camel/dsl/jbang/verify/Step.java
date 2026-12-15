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
package org.apache.camel.dsl.jbang.verify;

import java.util.List;

import org.apache.camel.dsl.jbang.verify.State.Exchange;

/**
 * A step of a route after its consumer: an EIP or a producer.
 */
public abstract sealed class Step extends Model
        permits LocalStep, RemoteSend, DirectCallModel, SplitModel, FilterModel, IdempotentConsumerModel, AggregatorModel,
        SedaProducerModel {

    /**
     * In and out: what the step does with exchange {@code x}, which is at this step. Each outcome is a branch of
     * {@code next}.
     */
    abstract void process(Search.Successors next, Exchange x);

    /**
     * The steps inside this step, as the steps of an idempotent consumer up to its end.
     */
    List<Step> block() {
        return List.of();
    }

    /**
     * Whether this step has a block, which ends with an instruction of its own in the program (an idempotent consumer,
     * a split, a filter, an aggregator), even when the block is empty.
     */
    boolean hasBlock() {
        return false;
    }

    /**
     * Other settings of this step that change when it commits or what a crash takes, to check with the same bounds.
     */
    List<Variant> variants() {
        return List.of();
    }

    /**
     * Another setting of a step, such as {@code eager=false}, with the step as it is with that setting.
     */
    record Variant(String label, Step step) {
    }
}
