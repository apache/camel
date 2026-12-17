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
package org.apache.camel.language.simple.ast;

import java.util.ArrayList;
import java.util.List;

import org.apache.camel.CamelContext;
import org.apache.camel.Expression;
import org.apache.camel.language.simple.types.SimpleToken;
import org.apache.camel.util.ObjectHelper;

/**
 * A part of a predicate in parentheses, such as {@code (${header.a} == 'x' || ${header.b} == 'x')}, which is evaluated
 * as one predicate before the operators around it (CAMEL-28468).
 */
public class GroupExpression extends BaseSimpleNode implements BlockStart {

    private final List<SimpleNode> nodes = new ArrayList<>();
    private SimpleNode node;

    public GroupExpression(SimpleToken token) {
        super(token);
    }

    @Override
    public boolean acceptAndAddNode(SimpleNode node) {
        nodes.add(node);
        return true;
    }

    /**
     * The nodes in the parentheses, which the parser prepares into the one predicate of the group.
     */
    public List<SimpleNode> getNodes() {
        return nodes;
    }

    /**
     * The predicate in the parentheses, once the parser has prepared it.
     */
    public SimpleNode getNode() {
        return node;
    }

    public void setNode(SimpleNode node) {
        this.node = node;
    }

    @Override
    public Expression createExpression(CamelContext camelContext, String expression) {
        ObjectHelper.notNull(node, "node", this);
        return node.createExpression(camelContext, expression);
    }

    @Override
    public String toString() {
        return "(" + (node != null ? node : nodes) + ")";
    }
}
