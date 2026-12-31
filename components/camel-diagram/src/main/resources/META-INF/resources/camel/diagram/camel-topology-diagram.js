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

// ─── Layout engine (ported from TopologyLayoutEngine.java) ──────────────────

const NODE_W = 180;
const NODE_H = 40;
const V_GAP = 50;
const H_GAP = 30;
const BAND_GAP = 80;
const PADDING = 30;
const ARROW_SIZE = 6;
// a line that goes back up: the space to the box above and below it, and to the line next to it
const LOOP_ABOVE = 12;
const LOOP_BELOW = 9;
const LANE_GAP = 4;

// ─── External endpoint helpers (ported from TopologyHelper.java) ────────────

function addExternalEndpoints(nodes, edges, data) {
    const ext = data.externalEndpoints;
    if (!ext) return;
    for (const ep of ext) {
        nodes.push({
            routeId: ep.id,
            description: ep.description ?? null,
            from: ep.uri,
            fromScheme: ep.scheme,
            nodeType: ep.direction === 'in' ? 'external-in' : 'external-out',
            exchangesTotal: ep.exchangesTotal ?? 0,
            exchangesFailed: ep.exchangesFailed ?? 0,
        });
        const edge = { endpoint: ep.uri, connectionType: 'external', poll: ep.poll === true };
        if (ep.direction === 'in') {
            edge.fromRouteId = ep.id;
            edge.toRouteId = ep.routeId;
        } else {
            edge.fromRouteId = ep.routeId;
            edge.toRouteId = ep.id;
        }
        edges.push(edge);
    }
}

function expandExternalEdges(nodes, edges) {
    const routeIds = new Set(
        nodes.filter(n => !n.nodeType || !n.nodeType.startsWith('external')).map(n => n.routeId),
    );
    const byEndpoint = new Map();
    for (const e of edges) {
        if (e.connectionType === 'external' && routeIds.has(e.fromRouteId) && routeIds.has(e.toRouteId)) {
            if (!byEndpoint.has(e.endpoint)) byEndpoint.set(e.endpoint, []);
            byEndpoint.get(e.endpoint).push(e);
        }
    }
    if (byEndpoint.size === 0) return;

    let idx = 0;
    for (const [uri, group] of byEndpoint) {
        const colonIdx = uri.indexOf(':');
        const extNode = {
            routeId: 'ext-' + idx++,
            from: uri,
            nodeType: 'external',
            // the scheme of the route that consumes from it, as the uri can be a property placeholder
            fromScheme: nodes.find(n => n.routeId === group[0].toRouteId)?.fromScheme
                ?? (colonIdx > 0 ? uri.substring(0, colonIdx) : undefined),
            exchangesTotal: 0,
            exchangesFailed: 0,
        };
        nodes.push(extNode);
        for (const orig of group) {
            // in the place of the original edge: the edges are in the order of the calls
            edges.splice(edges.indexOf(orig), 1,
                { fromRouteId: orig.fromRouteId, toRouteId: extNode.routeId, endpoint: uri, connectionType: 'external' },
                { fromRouteId: extNode.routeId, toRouteId: orig.toRouteId, endpoint: uri, connectionType: 'external' });
        }
    }
}

// ─── Sugiyama layout ────────────────────────────────────────────────────────

function assignRouteLayers(routeNodes, successors, predecessors) {
    const layers = new Map();
    const routeIds = new Set(routeNodes.map(n => n.routeId));
    const assigned = new Set();

    for (const n of routeNodes) {
        const preds = predecessors.get(n.routeId) ?? [];
        const hasRoutePred = preds.some(p => routeIds.has(p));
        if (n.nodeType === 'trigger' || !hasRoutePred) {
            layers.set(n.routeId, 0);
            assigned.add(n.routeId);
        }
    }
    if (assigned.size === 0 && routeNodes.length > 0) {
        layers.set(routeNodes[0].routeId, 0);
        assigned.add(routeNodes[0].routeId);
    }

    // a link that closes a loop does not move its target down, as the routes of the loop would move down forever
    const loops = new Map();
    const visited = new Set();
    function findLoops(routeId, way) {
        if (visited.has(routeId)) return;
        visited.add(routeId);
        way.add(routeId);
        for (const succ of (successors.get(routeId) ?? [])) {
            if (way.has(succ)) {
                if (!loops.has(routeId)) loops.set(routeId, new Set());
                loops.get(routeId).add(succ);
            } else {
                findLoops(succ, way);
            }
        }
        way.delete(routeId);
    }
    for (const n of routeNodes) {
        if (assigned.has(n.routeId)) findLoops(n.routeId, new Set());
    }

    let changed = true;
    while (changed) {
        changed = false;
        for (const n of routeNodes) {
            if (!assigned.has(n.routeId)) continue;
            for (const succ of (successors.get(n.routeId) ?? [])) {
                if (succ === n.routeId || !routeIds.has(succ) || loops.get(n.routeId)?.has(succ)) continue;
                const newLayer = layers.get(n.routeId) + 1;
                if (!assigned.has(succ) || layers.get(succ) < newLayer) {
                    layers.set(succ, newLayer);
                    assigned.add(succ);
                    changed = true;
                }
            }
        }
    }

    for (const n of routeNodes) {
        if (!layers.has(n.routeId)) layers.set(n.routeId, 0);
    }
    return layers;
}

// The nodes of a layer that are called by the same routes, in the order these are called
function callOrders(layer, nodeMap, successors, predecessors) {
    const byCallers = new Map();
    for (const nodeId of layer) {
        const callers = [...new Set(predecessors.get(nodeId) ?? [])]
            .filter(c => c !== nodeId && nodeMap.get(c).nodeType !== 'external-in');
        if (callers.length === 0) continue;
        const key = JSON.stringify([...callers].sort());
        if (!byCallers.has(key)) byCallers.set(key, { calls: successors.get(callers[0]), called: [] });
        byCallers.get(key).called.push(nodeId);
    }
    return [...byCallers.values()]
        .filter(g => g.called.length > 1)
        .map(g => g.called.sort((a, b) => g.calls.indexOf(a) - g.calls.indexOf(b)));
}

// Puts the nodes in the order they are called, in the places that they have together
function keepCallOrders(layer, orders) {
    for (const called of orders) {
        const ids = new Set(called);
        let next = 0;
        layer.forEach((id, i) => { if (ids.has(id)) layer[i] = called[next++]; });
    }
}

function minimizeCrossings(layerGroups, orders, successors, predecessors, extInLayer, extOutLayer) {
    function orderByBarycenter(layer, refLayers, neighbors) {
        // the position from the middle, as the layers are centered
        const refPos = new Map();
        for (const refLayer of refLayers) {
            refLayer.forEach((id, i) => refPos.set(id, 2 * i - refLayer.length + 1));
        }
        const bary = new Map();
        for (const nodeId of layer) {
            const connected = neighbors.get(nodeId) ?? [];
            if (connected.length === 0) { bary.set(nodeId, Infinity); continue; }
            let sum = 0, count = 0;
            for (const nb of connected) {
                const pos = refPos.get(nb);
                if (pos !== undefined) { sum += pos; count++; }
            }
            bary.set(nodeId, count > 0 ? sum / count : Infinity);
        }
        // two without a neighbor are equal (Infinity - Infinity is not a number)
        layer.sort((a, b) => (bary.get(a) === bary.get(b) ? 0 : bary.get(a) - bary.get(b)));
    }

    for (let pass = 0; pass < 4; pass++) {
        for (let i = 1; i < layerGroups.length; i++) {
            orderByBarycenter(layerGroups[i], [layerGroups[i - 1]], predecessors);
            keepCallOrders(layerGroups[i], orders[i]);
        }
        for (let i = layerGroups.length - 2; i >= 0; i--) {
            orderByBarycenter(layerGroups[i], [layerGroups[i + 1]], successors);
            keepCallOrders(layerGroups[i], orders[i]);
        }
    }
    // the routes that use the external systems can be in any layer
    if (extInLayer >= 0) orderByBarycenter(layerGroups[extInLayer], layerGroups, successors);
    if (extOutLayer >= 0) {
        orderByBarycenter(layerGroups[extOutLayer], layerGroups, predecessors);
        keepCallOrders(layerGroups[extOutLayer], orders[extOutLayer]);
    }
}

/** The routes that are only reached on an error (markErrorRoutes), and the external systems that only they send to. */
function onlyOnError(nodes, edges) {
    const answer = new Set(nodes.filter(n => n.onError || n.calledOnError).map(n => n.routeId));
    if (!answer.size) return answer;
    const systems = new Set(nodes.filter(n => isExternal(n.nodeType)).map(n => n.routeId));
    const used = new Set(edges.filter(e => !answer.has(e.fromRouteId)).flatMap(e => [e.fromRouteId, e.toRouteId]));
    for (const e of edges) {
        if (answer.has(e.fromRouteId) && systems.has(e.toRouteId) && !used.has(e.toRouteId)) answer.add(e.toRouteId);
    }
    return answer;
}

function layoutTopology(nodes, edges) {
    const aside = onlyOnError(nodes, edges);
    return aside.size === 0 || aside.size === nodes.length
        ? layoutLayers(nodes, edges) : layoutAside(nodes, edges, aside);
}

/**
 * Lays out the other routes as if there was no error handling, and then the routes that are only reached on an error at
 * the right, from the first row of the routes: they do not move the other routes.
 */
function layoutAside(nodes, edges, aside) {
    const main = layoutLayers(nodes.filter(n => !aside.has(n.routeId)),
        edges.filter(e => !aside.has(e.fromRouteId) && !aside.has(e.toRouteId)));
    const side = layoutLayers(nodes.filter(n => aside.has(n.routeId)),
        edges.filter(e => aside.has(e.fromRouteId) && aside.has(e.toRouteId)));

    const rows = new Map(main.layoutNodes.map(n => [n.layer, n.y]));
    const routes = main.layoutNodes.filter(n => n.nodeType !== 'external-in');
    const first = routes.length ? Math.min(...routes.map(n => n.layer)) : 0;
    const rightOf = list => Math.max(0, ...list.map(n => n.x + NODE_W));
    const sideLeft = Math.min(...side.layoutNodes.map(n => n.x));
    const oneRow = side.layoutNodes.every(n => n.layer === 0);
    const left = oneRow
        ? Math.max(rightOf(main.layoutNodes) - (rightOf(side.layoutNodes) - sideLeft),
            rightOf(main.layoutNodes.filter(n => n.layer === first)) + 2 * H_GAP)
        : rightOf(main.layoutNodes) + 2 * H_GAP;
    for (const n of [...side.layoutNodes].sort((a, b) => a.layer - b.layer)) {
        n.x += left - sideLeft;
        n.layer += first;
        if (!rows.has(n.layer)) rows.set(n.layer, Math.max(...rows.values()) + NODE_H + V_GAP);
        n.y = rows.get(n.layer);
    }

    const layoutNodes = [...main.layoutNodes, ...side.layoutNodes];
    const layoutEdges = [...main.layoutEdges, ...side.layoutEdges];
    const byId = new Map(layoutNodes.map(n => [n.routeId, n]));
    for (const e of edges) {
        // a route for errors that sends to a route of the normal flow
        const from = byId.get(e.fromRouteId), to = byId.get(e.toRouteId);
        if (from && to && aside.has(e.fromRouteId) && !aside.has(e.toRouteId)) {
            layoutEdges.push({ from, to, endpoint: e.endpoint, connectionType: e.connectionType,
                backEdge: from.layer >= to.layer, selfLoop: false, poll: e.poll });
        }
    }
    const totalWidth = rightOf(layoutNodes) + PADDING;
    const totalHeight = Math.max(...layoutNodes.map(n => n.y + NODE_H)) + PADDING;
    return { layoutNodes, layoutEdges, totalWidth, totalHeight };
}

function layoutLayers(nodes, edges) {
    if (!nodes.length) return { layoutNodes: [], layoutEdges: [], totalWidth: 0, totalHeight: 0 };

    const extInNodes = [], extOutNodes = [], routeNodes = [];
    for (const n of nodes) {
        if (n.nodeType === 'external-in') extInNodes.push(n);
        else if (n.nodeType === 'external-out') extOutNodes.push(n);
        else routeNodes.push(n);
    }

    const nodeMap = new Map();
    for (const n of nodes) nodeMap.set(n.routeId, n);

    const successors = new Map(), predecessors = new Map();
    for (const n of nodes) {
        successors.set(n.routeId, []);
        predecessors.set(n.routeId, []);
    }
    for (const e of edges) {
        if (nodeMap.has(e.fromRouteId) && nodeMap.has(e.toRouteId)) {
            successors.get(e.fromRouteId).push(e.toRouteId);
            predecessors.get(e.toRouteId).push(e.fromRouteId);
        }
    }

    const hasExtIn = extInNodes.length > 0;
    const hasExtOut = extOutNodes.length > 0;
    const layers = assignRouteLayers(routeNodes, successors, predecessors);

    if (hasExtIn) {
        for (const [key, val] of layers) layers.set(key, val + 1);
    }
    for (const n of extInNodes) layers.set(n.routeId, 0);

    let maxRouteLayer = 0;
    for (const [key, val] of layers) {
        if (!extOutNodes.some(n => n.routeId === key)) maxRouteLayer = Math.max(maxRouteLayer, val);
    }
    const outLayer = maxRouteLayer + 1;
    for (const n of extOutNodes) layers.set(n.routeId, outLayer);

    const maxLayer = Math.max(...layers.values(), 0);
    const layerGroups = Array.from({ length: maxLayer + 1 }, () => []);
    for (const n of nodes) {
        const l = layers.get(n.routeId) ?? 0;
        layerGroups[l].push(n.routeId);
    }

    // the routes that a route calls stay in the order of the calls, also when it gives more crossings
    const orders = layerGroups.map(layer => callOrders(layer, nodeMap, successors, predecessors));
    const extInLayer = hasExtIn ? 0 : -1;
    const extOutLayer = hasExtOut ? outLayer : -1;
    minimizeCrossings(layerGroups, orders, successors, predecessors, extInLayer, extOutLayer);

    // Assign coordinates
    let maxLayerWidth = 0;
    for (const layer of layerGroups) {
        const w = layer.length * (NODE_W + H_GAP) - H_GAP;
        maxLayerWidth = Math.max(maxLayerWidth, w);
    }

    const layoutNodes = new Map();
    let cumY = PADDING;
    for (let li = 0; li < layerGroups.length; li++) {
        const layer = layerGroups[li];
        const lw = layer.length * (NODE_W + H_GAP) - H_GAP;
        const startX = PADDING + (maxLayerWidth - lw) / 2;
        for (let i = 0; i < layer.length; i++) {
            const rid = layer[i];
            const info = nodeMap.get(rid);
            layoutNodes.set(rid, {
                routeId: rid,
                description: info.description,
                from: info.from,
                fromScheme: info.fromScheme,
                onError: info.onError,
                onErrorLines: info.onErrorLines,
                calledOnError: info.calledOnError,
                nodeType: info.nodeType,
                connectionType: info.connectionType,
                x: startX + i * (NODE_W + H_GAP),
                y: cumY,
                width: NODE_W,
                height: NODE_H,
                layer: li,
                exchangesTotal: info.exchangesTotal ?? 0,
                exchangesFailed: info.exchangesFailed ?? 0,
            });
        }
        let gap = V_GAP;
        if (li === extInLayer || (extOutLayer >= 0 && li === extOutLayer - 1)) gap = BAND_GAP;
        cumY += NODE_H + gap;
    }

    // Build layout edges
    const layoutEdges = [];
    for (const e of edges) {
        const from = layoutNodes.get(e.fromRouteId);
        const to = layoutNodes.get(e.toRouteId);
        if (from && to) {
            const backEdge = (layers.get(e.fromRouteId) ?? 0) >= (layers.get(e.toRouteId) ?? 0)
                && e.fromRouteId !== e.toRouteId;
            const selfLoop = e.fromRouteId === e.toRouteId;
            layoutEdges.push({ from, to, endpoint: e.endpoint, connectionType: e.connectionType, backEdge, selfLoop, poll: e.poll });
        }
    }

    const allNodes = [...layoutNodes.values()];
    const totalWidth = allNodes.reduce((m, n) => Math.max(m, n.x + NODE_W), 0) + PADDING;
    const totalHeight = allNodes.reduce((m, n) => Math.max(m, n.y + NODE_H), 0) + PADDING;
    return { layoutNodes: allNodes, layoutEdges, totalWidth, totalHeight };
}

// ─── Lines that go back up ──────────────────────────────────────────────────

/** Whether a line goes to a route in the same row or above, such as in a loop. */
function goesBack(edge) {
    return !edge.selfLoop && edge.to.y <= edge.from.y;
}

/**
 * The corners of the lines that go back up. Such a line goes out below its box, up through a gap between the boxes, and
 * in from above, as straight up it would be behind the boxes.
 */
function routeLoops(nodes, edges) {
    const answer = new Map();
    const loops = edges.filter(goesBack);
    if (!loops.length) return answer;
    // the vertical ways that are taken: by the long lines down, and by the loops themselves
    const taken = edges.filter(e => !goesBack(e) && !e.selfLoop && e.to.y - e.from.y - NODE_H > BAND_GAP)
        .map(e => ({ x: e.to.x + NODE_W / 2, top: e.from.y + NODE_H, bottom: e.to.y }));
    const leftmost = Math.min(...nodes.map(n => n.x));
    const rightmost = Math.max(...nodes.map(n => n.x + NODE_W));
    const perRow = new Map();
    // lines next to each other in the space between two rows
    const nextInRow = key => {
        const count = perRow.get(key) ?? 0;
        perRow.set(key, count + 1);
        return (count % 3) * LANE_GAP;
    };
    // the short ones first, so they are the inner ones
    for (const e of [...loops].sort((a, b) => (a.from.y - a.to.y) - (b.from.y - b.to.y))) {
        const fromCx = e.from.x + NODE_W / 2;
        const toCx = e.to.x + NODE_W / 2;
        const top = e.to.y - LOOP_ABOVE - nextInRow(`above ${e.to.y}`);
        const bottom = e.from.y + NODE_H + LOOP_BELOW + nextInRow(`below ${e.from.y}`);
        const between = nodes.filter(n => n.y < bottom && n.y + NODE_H > top);
        const free = x => x > leftmost
            && !between.some(n => x > n.x - LANE_GAP && x < n.x + NODE_W + LANE_GAP)
            && !taken.some(t => Math.abs(t.x - x) < LANE_GAP && t.top < bottom && t.bottom > top);
        const lanes = [];
        for (const n of between) {
            for (let d = 2 * LANE_GAP; d < H_GAP - LANE_GAP; d += LANE_GAP) {
                lanes.push(n.x + NODE_W + d, n.x - d);
            }
        }
        // there is always a way at the right of all boxes
        for (let i = 0; i <= taken.length; i++) lanes.push(rightmost + (i + 2) * LANE_GAP);
        const way = x => Math.abs(x - fromCx) + Math.abs(x - toCx);
        const x = lanes.filter(free).sort((a, b) => way(a) - way(b) || b - a)[0];
        taken.push({ x, top, bottom });
        answer.set(e, [[fromCx, e.from.y + NODE_H], [fromCx, bottom], [x, bottom], [x, top], [toCx, top], [toCx, e.to.y]]);
    }
    return answer;
}

/** The first coordinate at the right that the lines do not reach. */
function rightOfLoops(loops) {
    return Math.max(0, ...[...loops.values()].flat().map(p => p[0]));
}

// ─── Error handling (ported from TopologyErrorFrame.java) ───────────────────

/** The given routes, and all that the links lead to from them. */
function reach(from, links) {
    const next = new Map();
    for (const e of links) {
        if (!next.has(e.fromRouteId)) next.set(e.fromRouteId, []);
        next.get(e.fromRouteId).push(e.toRouteId);
    }
    const answer = new Set(from);
    const todo = [...from];
    while (todo.length) {
        for (const id of next.get(todo.shift()) ?? []) {
            if (!answer.has(id)) {
                answer.add(id);
                todo.push(id);
            }
        }
    }
    return answer;
}

/**
 * All that is reached only on error: the targets of the error paths, and what these call, directly or through each
 * other, when the normal flow does not reach it.
 */
function reachedOnlyOnError(calls, errors) {
    const targets = new Set(errors.map(e => e.toRouteId).filter(id => id));
    const answer = reach(targets, calls);
    if (!answer.size) return answer;
    // the normal flow starts where no error leads to
    const all = [...calls, ...errors];
    const starts = new Set(all.map(e => e.fromRouteId).filter(id => !answer.has(id)));
    for (const target of targets) {
        if (reach(starts, all).has(target)) continue;
        // the failure comes from a route that is only seen as called from here: the message is sent back to it
        const sources = new Set(errors.filter(e => e.toRouteId === target && !targets.has(e.fromRouteId))
            .map(e => e.fromRouteId));
        const open = calls.filter(e => e.connectionType === 'external' && sources.has(e.toRouteId)).map(e => e.toRouteId);
        for (const id of open.length ? open : sources) starts.add(id);
    }
    const normal = reach(starts, calls);
    for (const id of normal) answer.delete(id);
    return answer;
}

/** The routes that are only reached on error: with the external systems left out, as these are not marked. */
function routesOnlyOnError(nodes, calls, errors) {
    const reached = reachedOnlyOnError(calls, errors);
    for (const n of nodes) {
        if (isExternal(n.nodeType)) reached.delete(n.routeId);
    }
    return reached;
}

/**
 * The external systems only the routes in the frame link to, each under the first route that uses it, and the links in
 * the frame: to them, and between its routes.
 */
function frameExternals(nodes, calls, errorOnly) {
    const linked = new Set();
    for (const e of calls) {
        if (!errorOnly.has(e.fromRouteId) && !errorOnly.has(e.toRouteId)) {
            linked.add(e.fromRouteId);
            linked.add(e.toRouteId);
        }
    }
    const byId = new Map(nodes.map(n => [n.routeId, n]));
    const byRoute = new Map();
    const placed = new Set();
    const links = [];
    for (const e of calls) {
        const target = byId.get(e.toRouteId);
        if (errorOnly.has(e.fromRouteId) && errorOnly.has(e.toRouteId)) {
            links.push(e);
        } else if (errorOnly.has(e.fromRouteId) && target && isExternal(target.nodeType) && !linked.has(e.toRouteId)) {
            if (!placed.has(target.routeId)) {
                placed.add(target.routeId);
                if (!byRoute.has(e.fromRouteId)) byRoute.set(e.fromRouteId, []);
                byRoute.get(e.fromRouteId).push(target);
            }
            links.push(e);
        }
    }
    return { byRoute, links };
}

/**
 * Takes the routes reached only on error, the routes that only these call, and the external systems only they use, out
 * of the topology: they are removed from the nodes, and their links from the calls.
 */
function takeErrorRoutes(nodes, calls, errors) {
    const errorOnly = routesOnlyOnError(nodes, calls, errors);
    const routes = nodes.filter(n => errorOnly.has(n.routeId));
    const externals = frameExternals(nodes, calls, errorOnly);
    const taken = new Set(errorOnly);
    for (const list of externals.byRoute.values()) {
        for (const n of list) taken.add(n.routeId);
    }
    for (let i = nodes.length - 1; i >= 0; i--) {
        if (taken.has(nodes[i].routeId)) nodes.splice(i, 1);
    }
    for (let i = calls.length - 1; i >= 0; i--) {
        if (taken.has(calls[i].fromRouteId) || taken.has(calls[i].toRouteId)) calls.splice(i, 1);
    }
    return { routes, externals };
}

function errorPathLabel(e) {
    const how = e.via === 'errorHandler' ? 'dead letter' : e.via;
    const what = e.handling == null ? 'decided at runtime'
        : e.handling === 'notHandled' ? 'not handled, goes on to the caller' : e.handling;
    return `${how}, ${what}`;
}

/** Marks the routes that are only reached on an error, with where their failures come from. */
function markErrorRoutes(nodes, calls, errors) {
    const errorOnly = routesOnlyOnError(nodes, calls, errors);
    const targets = new Set(errors.map(e => e.toRouteId));
    const names = new Map(nodes.map(n => [n.routeId, n.description || n.routeId]));
    for (const n of nodes) {
        if (!errorOnly.has(n.routeId)) continue;
        if (!targets.has(n.routeId)) {
            n.calledOnError = true;
            continue;
        }
        const from = [...new Set(errors.filter(e => e.toRouteId === n.routeId && e.fromRouteId !== n.routeId)
            .map(e => e.fromRouteId))];
        n.onError = from.length === 0 ? 'on error'
            : from.length === 1 ? `on error, from ${names.get(from[0]) ?? from[0]}` : `on error, from ${from.length} routes`;
        n.onErrorLines = errorLines(n.routeId, errors);
    }
}

/** Whether a link is between routes that are only reached on an error. */
function isBetweenErrorRoutes(edge) {
    const onError = n => !!n.onError || !!n.calledOnError;
    return onError(edge.from) && onError(edge.to);
}

/** The links between routes for errors last, over the others where they share their way. */
function errorEdgesLast(edges) {
    return [...edges].sort((a, b) => isBetweenErrorRoutes(a) - isBetweenErrorRoutes(b));
}

/** Where the failures of a route come from and how they are handled, one line per route that sends there. */
function errorLines(routeId, errors) {
    const bySource = new Map();
    const seen = new Set();
    for (const e of errors) {
        if (e.toRouteId !== routeId) continue;
        const key = [e.fromRouteId, e.via, e.handling].join('|');
        if (seen.has(key)) continue;
        seen.add(key);
        if (!bySource.has(e.fromRouteId)) bySource.set(e.fromRouteId, []);
        bySource.get(e.fromRouteId).push(errorPathLabel(e));
    }
    const lines = [];
    for (const [from, labels] of bySource) {
        lines.push(from === routeId
            ? `\u26A0 own failures: ${labels.join(' \u00B7 ')}`
            : `\u25C2 ${from}: ${labels.join(' \u00B7 ')}`);
    }
    return lines;
}

/**
 * Places the routes reached only on error in a row below the other routes, and below that the routes and the external
 * systems that only they reach.
 */
function placeErrorFrame(taken, happyWidth, happyHeight) {
    const top = happyHeight + 12;
    const boxesY = top + 30;
    // what is in the frame is laid out as a topology of its own, and then moved into it
    const content = [...taken.routes, ...[...taken.externals.byRoute.values()].flat()];
    const inner = layoutLayers(content, taken.externals.links);
    const left = Math.min(...inner.layoutNodes.map(n => n.x));
    let width = happyWidth;
    let bottom = boxesY;
    let lastRow = 0;
    for (const n of inner.layoutNodes) {
        n.x += PADDING - left;
        n.y = boxesY + n.layer * (NODE_H + V_GAP);
        width = Math.max(width, n.x + NODE_W + PADDING);
        bottom = Math.max(bottom, n.y + NODE_H + 16);
        lastRow = Math.max(lastRow, n.y);
    }
    const loops = routeLoops(inner.layoutNodes, inner.layoutEdges);
    if ([...loops.keys()].some(e => e.from.y === lastRow)) bottom += 2 * LOOP_BELOW;
    width = Math.max(width, rightOfLoops(loops) + PADDING);
    return { top, nodes: inner.layoutNodes, edges: inner.layoutEdges, loops, bottom, width, height: bottom + 12 };
}

// ─── Web component ──────────────────────────────────────────────────────────

function isExternal(nodeType) {
    return nodeType === 'external-in' || nodeType === 'external-out' || nodeType === 'external';
}

// Measure text with an offscreen 2D canvas using the same font the SVG inherits. Returns null when no canvas
// context is available so callers can fall back to a character-count estimate.
let measureCtx = null;
function measureWidth(text, fontSize, fontFamily = 'system-ui, sans-serif') {
    if (measureCtx === null) {
        measureCtx = document.createElement('canvas').getContext('2d') || false;
    }
    if (!measureCtx) return null;
    measureCtx.font = `${fontSize}px ${fontFamily}`;
    return measureCtx.measureText(String(text)).width;
}

// Trim a label so it fits a pixel width. SVG <text> is proportional, so a fixed character budget cannot
// guarantee a label stays inside its node; drop trailing characters until the text plus an ellipsis fits.
// When `paren` is set the surrounding parentheses are part of the measurement so the ellipsis lands inside them.
function fitText(text, maxWidth, fontSize = 11, paren = false, fontFamily = 'system-ui, sans-serif') {
    if (!text) return '';
    const wrap = paren ? (v) => `(${v})` : (v) => v;
    let s = String(text).replace(/^\.+/, '');
    let w = measureWidth(wrap(s), fontSize, fontFamily);
    if (w === null) {
        const maxLen = Math.max(1, Math.floor(maxWidth / (fontSize * 0.6)) - (paren ? 2 : 0));
        return s.length > maxLen ? wrap(s.slice(0, maxLen - 1) + '…') : wrap(s);
    }
    if (w <= maxWidth) return wrap(s);
    while (s.length > 0 && measureWidth(wrap(s + '…'), fontSize, fontFamily) > maxWidth) {
        s = s.slice(0, -1);
    }
    return wrap(s.replace(/\s+$/, '') + '…');
}

function esc(s) {
    return String(s ?? '')
        .replace(/&/g, '&amp;')
        .replace(/</g, '&lt;')
        .replace(/>/g, '&gt;')
        .replace(/"/g, '&quot;');
}

const COMPONENT_STYLE = `
  :host {
    display: block;
    width: fit-content;
    min-width: 100%;
    font-family: var(--ctd-font, system-ui, sans-serif);
    font-size: var(--ctd-font-size, 12px);
    color: var(--ctd-fg, #1e293b);
  }
  @media (prefers-color-scheme: dark) {
    :host { color: var(--ctd-fg, #e2e8f0); }
  }
  .wrap {
    display: flex;
    align-items: flex-start;
    justify-content: center;
    background: var(--ctd-bg, transparent);
    /* Node-box fill tracks the theme so light text never lands on a light box (and vice versa). */
    --ctd-node-bg: var(--ctd-bg, #ffffff);
    padding: 12px;
  }
  @media (prefers-color-scheme: dark) {
    .wrap {
      background: var(--ctd-bg, #0f172a);
      --ctd-node-bg: var(--ctd-bg, #0f172a);
    }
  }
  .error   { color: #ef4444; padding: 8px; }
  .loading { opacity: .6; padding: 8px; }
  svg { display: block; overflow: visible; }
`;

// SVG icon paths from Lucide (https://lucide.dev) — ISC License
// Copyright (c) Lucide Contributors 2022; portions (c) Cole Bemis 2013-2022 (Feather, MIT)
const ICONS = {
    workflow:  '<rect width="8" height="8" x="3" y="3" rx="2"/><path d="M7 11v4a2 2 0 0 0 2 2h4"/><rect width="8" height="8" x="13" y="13" rx="2"/>',
    'log-in':  '<path d="M15 3h4a2 2 0 0 1 2 2v14a2 2 0 0 1-2 2h-4"/><polyline points="10 17 15 12 10 7"/><line x1="15" x2="3" y1="12" y2="12"/>',
    zap:       '<path d="M4 14a1 1 0 0 1-.78-1.63l9.9-10.2a.5.5 0 0 1 .86.46l-1.92 6.02A1 1 0 0 0 13 10h7a1 1 0 0 1 .78 1.63l-9.9 10.2a.5.5 0 0 1-.86-.46l1.92-6.02A1 1 0 0 0 11 14z"/>',
    layers:    '<path d="m12.83 2.18a2 2 0 0 0-1.66 0L2.6 6.08a1 1 0 0 0 0 1.83l8.58 3.91a2 2 0 0 0 1.66 0l8.58-3.9a1 1 0 0 0 0-1.83Z"/><path d="m22 17.65-9.17 4.16a2 2 0 0 1-1.66 0L2 17.65"/><path d="m22 12.65-9.17 4.16a2 2 0 0 1-1.66 0L2 12.65"/>',
    'message-square': '<path d="M21 15a2 2 0 0 1-2 2H7l-4 4V5a2 2 0 0 1 2-2h14a2 2 0 0 1 2 2z"/>',
    mail:      '<rect width="20" height="16" x="2" y="4" rx="2"/><path d="m22 7-8.97 5.7a1.94 1.94 0 0 1-2.06 0L2 7"/>',
    'alert-triangle': '<path d="m21.73 18-8-14a2 2 0 0 0-3.48 0l-8 14A2 2 0 0 0 4 21h16a2 2 0 0 0 1.73-3Z"/><path d="M12 9v4"/><path d="M12 17h.01"/>',
    folder:    '<path d="M20 20a2 2 0 0 0 2-2V8a2 2 0 0 0-2-2h-7.9a2 2 0 0 1-1.69-.9L9.6 3.9A2 2 0 0 0 7.93 3H4a2 2 0 0 0-2 2v13a2 2 0 0 0 2 2Z"/>',
    globe:     '<circle cx="12" cy="12" r="10"/><path d="M12 2a14.5 14.5 0 0 0 0 20 14.5 14.5 0 0 0 0-20"/><path d="M2 12h20"/>',
    database:  '<ellipse cx="12" cy="5" rx="9" ry="3"/><path d="M3 5V19A9 3 0 0 0 21 19V5"/><path d="M3 12A9 3 0 0 0 21 12"/>',
    bot:       '<path d="M12 8V4H8"/><rect width="16" height="12" x="4" y="8" rx="2"/><path d="M2 14h2"/><path d="M20 14h2"/><path d="M15 13v2"/><path d="M9 13v2"/>',
    clock:     '<circle cx="12" cy="12" r="10"/><polyline points="12 6 12 12 16 14"/>',
    link:      '<path d="M9 17H7A5 5 0 0 1 7 7h2"/><path d="M15 7h2a5 5 0 1 1 0 10h-2"/><line x1="8" x2="16" y1="12" y2="12"/>',
    server:    '<rect width="20" height="8" x="2" y="2" rx="2"/><rect width="20" height="8" x="2" y="14" rx="2"/><path d="M6 6h.01"/><path d="M6 18h.01"/>',
    cloud:     '<path d="M17.5 19H9a7 7 0 1 1 6.71-9h1.79a4.5 4.5 0 1 1 0 9Z"/>',
};

// ─── Kinds of external systems (the same as in RouteDiagramIcons.java) ──────

const SYSTEM_ICONS = {
    layers: 'kafka kafka-share jms activemq activemq6 amqp sjms sjms2 spring-rabbitmq pulsar paho '
        + 'paho-mqtt5 vertx-mqtt hivemq nats rocketmq iggy jt400 vertx xmpp cometd cometds aws2-sqs '
        + 'aws2-sns aws2-kinesis aws2-kinesis-firehose aws2-ddbstream aws2-eventbridge '
        + 'google-pubsub azure-servicebus azure-eventhubs azure-eventgrid azure-storage-queue '
        + 'hazelcast-queue hazelcast-topic ignite-queue ignite-messaging',
    mail: 'smtp smtps imap imaps pop3 pop3s aws2-ses google-mail google-mail-stream',
    'message-square': 'slack telegram whatsapp microsoft-teams twilio',
    folder: 'file ftp ftps sftp mina-sftp scp smb file-watch google-drive dropbox box azure-files',
    globe: 'http https platform-http rest rest-openapi rest-postman netty-http vertx-http undertow '
        + 'jetty servlet cxf cxfrs spring-ws graphql grpc odata atmosphere-websocket '
        + 'vertx-websocket',
    database: 'sql sql-stored jdbc spring-jdbc jpa hibernate jooq mybatis mybatis-bean mongodb '
        + 'mongodb-gridfs cql couchdb couchbase arangodb influxdb influxdb2 clickhouse duckdb '
        + 'pgevent pg-replication-slot pgvector milvus qdrant weaviate pinecone neo4j elasticsearch '
        + 'elasticsearch-rest-client opensearch solr spring-redis infinispan aws2-ddb aws2-athena '
        + 'aws2-timestream aws2-redshift-data azure-cosmosdb google-bigquery google-bigquery-sql '
        + 'google-firestore',
    bot: 'openai huggingface llm ibm-watsonx-ai google-vertexai a2a',
    clock: 'timer scheduler quartz cron',
    link: 'direct seda disruptor',
    cloud: 'knative salesforce minio',
};

const SYSTEM_PREFIX_ICONS = [
    ['debezium-', 'database'], ['langchain4j-', 'bot'], ['spring-ai-', 'bot'], ['aws-bedrock', 'bot'],
    ['aws', 'cloud'], ['azure-', 'cloud'], ['google-', 'cloud'], ['alibaba-', 'cloud'], ['hwcloud-', 'cloud'],
    ['ibm-', 'cloud'], ['kubernetes-', 'cloud'], ['openshift-', 'cloud'], ['openstack-', 'cloud'],
];

const ICON_BY_SCHEME = new Map(
    Object.entries(SYSTEM_ICONS).flatMap(([icon, schemes]) => schemes.split(' ').map(s => [s, icon])),
);

/** The icon of the kind of an external system; a neutral icon when the scheme has none, or is not known. */
function systemIcon(scheme) {
    const s = scheme ?? '';
    return ICONS[ICON_BY_SCHEME.get(s) ?? SYSTEM_PREFIX_ICONS.find(([p]) => s.startsWith(p))?.[1] ?? 'server'];
}

function iconFor(nodeType, scheme) {
    if (isExternal(nodeType)) return systemIcon(scheme);
    if (nodeType === 'trigger') return ICONS.zap;
    return ICONS.workflow;
}

function nodeColor(nodeType) {
    if (isExternal(nodeType)) return 'var(--ctd-color-external, #64748b)';
    if (nodeType === 'trigger') return 'var(--ctd-color-trigger, #f59e0b)';
    return 'var(--ctd-color-route, #6366f1)';
}

/**
 * A web component that renders Apache Camel topology diagrams as interactive SVG.
 *
 * Attributes:
 *   src       - URL of the route-topology dev console endpoint (required)
 *   refresh   - polling interval in ms; 0 = disabled (default: 0)
 *   metric    - show live metrics (default: true)
 *   external  - include external endpoint nodes (default: true)
 *   interlink - show intermediary nodes for routes connected via shared externals (default: true)
 *   errors    - "true" draws the routes reached only on error (such as the target of a dead letter channel) in a
 *               frame below the other routes, with the external systems only they use; otherwise they are at the
 *               right of the other routes (default: false)
 *
 * CSS custom properties (all optional):
 *   --ctd-bg, --ctd-node-bg, --ctd-fg, --ctd-edge, --ctd-font, --ctd-font-size
 *   --ctd-color-route, --ctd-color-trigger, --ctd-color-external, --ctd-color-warning
 *
 * @since 4.21
 */
class CamelTopologyDiagram extends HTMLElement {
    static observedAttributes = ['src', 'refresh', 'metric', 'external', 'interlink', 'errors'];

    #src = '';
    #refresh = 0;
    #metric = true;
    #external = true;
    #interlink = true;
    #errors = false;
    #timer = null;
    #controller = null;
    #data = null;
    #error = null;

    constructor() {
        super();
        this.attachShadow({ mode: 'open' });
    }

    //noinspection JSUnusedGlobalSymbols
    connectedCallback() {
        this.#scheduleRefresh();
        this.#render();
        this.#doFetch();
    }

    //noinspection JSUnusedGlobalSymbols
    disconnectedCallback() {
        clearInterval(this.#timer);
        this.#timer = null;
        this.#controller?.abort();
    }

    //noinspection JSUnusedGlobalSymbols
    attributeChangedCallback(name, oldValue, newValue) {
        if (oldValue === newValue) return;
        switch (name) {
            case 'src':
                this.#src = newValue ?? '';
                if (this.isConnected) this.#doFetch();
                break;
            case 'metric':
                this.#metric = newValue !== 'false';
                if (this.isConnected) this.#doFetch();
                break;
            case 'external':
                this.#external = newValue !== 'false';
                if (this.isConnected) this.#render();
                break;
            case 'interlink':
                this.#interlink = newValue !== 'false';
                if (this.isConnected) this.#render();
                break;
            case 'errors':
                this.#errors = newValue != null && newValue !== 'false';
                if (this.isConnected) this.#render();
                break;
            case 'refresh':
                this.#refresh = Number(newValue) || 0;
                if (this.isConnected) this.#scheduleRefresh();
                break;
        }
    }

    #scheduleRefresh() {
        clearInterval(this.#timer);
        this.#timer = null;
        if (this.#refresh > 0) {
            this.#timer = setInterval(() => this.#doFetch(), this.#refresh);
        }
    }

    async #doFetch() {
        const src = this.#src?.trim();
        if (!src) return;
        this.#controller?.abort();
        this.#controller = new AbortController();
        try {
            const url = new URL(src, location.href);
            url.searchParams.set('external', 'true');
            url.searchParams.set('metric', String(this.#metric));
            const res = await fetch(url, {
                signal: this.#controller.signal,
                headers: { 'Accept': 'application/json' },
            });
            if (!res.ok) {
                this.#error = `HTTP ${res.status} ${res.statusText}`;
                this.#render();
                return;
            }
            let data = await res.json();
            if (data && !Array.isArray(data.nodes) && data['route-topology']) {
                data = data['route-topology'];
            }
            if (!Array.isArray(data?.nodes)) {
                this.#error = 'Unexpected response: missing nodes array';
                this.#render();
                return;
            }
            this.#data = data;
            this.#error = null;
            this.#render();
        } catch (e) {
            if (e.name !== 'AbortError') {
                this.#error = e.message;
                this.#render();
            }
        }
    }

    #render() {
        this.shadowRoot.innerHTML = this.#buildHTML();
    }

    #buildHTML() {
        const style = `<style>${COMPONENT_STYLE}</style>`;
        if (this.#error) return `${style}<div class="wrap"><p class="error">⚠ ${esc(this.#error)}</p></div>`;
        if (!this.#data) return `${style}<div class="wrap"><p class="loading">Loading topology…</p></div>`;
        return style + `<div class="wrap">${this.#topologyHTML()}</div>`;
    }

    #topologyHTML() {
        const data = this.#data;
        const fontFamily = getComputedStyle(this).getPropertyValue('--ctd-font').trim() || 'system-ui, sans-serif';

        // Parse nodes and edges
        const nodes = (data.nodes ?? []).map(n => ({
            routeId: n.routeId,
            description: n.description ?? null,
            from: n.from,
            fromScheme: n.fromScheme,
            nodeType: n.nodeType ?? 'route',
            exchangesTotal: n.exchangesTotal ?? 0,
            exchangesFailed: n.exchangesFailed ?? 0,
        }));
        // an error path is no call: a route sends there only when it handles a failure (Camel 4.23 or newer)
        const edges = (data.edges ?? []).filter(e => e.kind !== 'error').map(e => ({
            fromRouteId: e.fromRouteId,
            toRouteId: e.toRouteId,
            endpoint: e.endpoint,
            connectionType: e.connectionType ?? 'internal',
        }));
        const errors = (data.edges ?? []).filter(e => e.kind === 'error');

        if (this.#external) {
            addExternalEndpoints(nodes, edges, data);
            if (this.#interlink) {
                expandExternalEdges(nodes, edges);
            }
        }

        // the routes reached only on error go into a frame below the others, with the external systems only they use
        markErrorRoutes(nodes, edges, errors);
        const taken = this.#errors ? takeErrorRoutes(nodes, edges, errors) : null;
        const { layoutNodes, layoutEdges, totalWidth, totalHeight } = layoutTopology(nodes, edges);
        if (!layoutNodes.length && !taken?.routes.length) return '<p class="loading">No routes</p>';

        const loops = routeLoops(layoutNodes, layoutEdges);
        let edgeSvg = errorEdgesLast(layoutEdges).map(e => this.#edgeHTML(e, loops.get(e))).join('');
        let nodeSvg = layoutNodes.map(n => this.#nodeHTML(n, fontFamily)).join('');
        let frameSvg = '';
        let width = Math.max(totalWidth, rightOfLoops(loops) + PADDING / 2);
        let height = totalHeight;
        if (taken?.routes.length) {
            const frame = placeErrorFrame(taken, totalWidth, totalHeight);
            width = Math.max(width, frame.width);
            height = frame.height;
            const title = 'Error handling';
            const titleW = (measureWidth(title, 11, fontFamily) ?? title.length * 6.5) + 8;
            frameSvg = `
      <rect x="${PADDING / 2}" y="${frame.top}" width="${width - PADDING}" height="${frame.bottom - frame.top}"
            rx="8" ry="8" fill="none" stroke="var(--ctd-edge, #94a3b8)" stroke-width="1.5" stroke-dasharray="6 4"/>
      <rect x="${PADDING}" y="${frame.top - 8}" width="${titleW}" height="16" fill="var(--ctd-node-bg, #ffffff)"/>
      <text x="${PADDING + 4}" y="${frame.top + 4}" font-size="11" font-weight="600" fill="currentColor">${title}</text>`;
            edgeSvg += errorEdgesLast(frame.edges).map(e => this.#edgeHTML(e, frame.loops.get(e))).join('');
            nodeSvg += frame.nodes.map(n => this.#nodeHTML(n, fontFamily)).join('');
        }

        return `<svg width="${width}" height="${height}" viewBox="0 0 ${width} ${height}"
                     aria-label="Route topology diagram">
            ${frameSvg}${edgeSvg}${nodeSvg}
        </svg>`;
    }

    #edgeHTML(edge, corners) {
        if (edge.selfLoop) return '';

        const ext = isExternal(edge.from.nodeType) || isExternal(edge.to.nodeType);
        const dashAttr = ext ? ' stroke-dasharray="6 4"' : '';
        const color = isBetweenErrorRoutes(edge) ? 'var(--ctd-color-warning, #d4a72c)' : 'var(--ctd-edge, #94a3b8)';
        const fromCx = edge.from.x + NODE_W / 2;
        const fromBy = edge.from.y + NODE_H;
        const toCx = edge.to.x + NODE_W / 2;
        const toTy = edge.to.y;
        const endY = toTy - ARROW_SIZE / 2;

        // a line that passes a row bends right below its start, as it would else pass behind the box below that
        const bendY = toTy - fromBy > BAND_GAP ? fromBy + V_GAP / 2 : (fromBy + toTy) / 2;
        const path = corners
            ? 'M' + [...corners.slice(0, -1), [toCx, endY]].map(p => p.join(',')).join(' L')
            : fromCx === toCx
            ? `M${fromCx},${fromBy} L${toCx},${endY}`
            : `M${fromCx},${fromBy} L${fromCx},${bendY} L${toCx},${bendY} L${toCx},${endY}`;

        // the head of the arrow points up when the route reads from the system
        const [base, tip] = edge.poll ? [toTy, toTy - ARROW_SIZE] : [toTy - ARROW_SIZE, toTy];

        return `
      <path d="${path}" fill="none"
            stroke="${color}" stroke-width="1.5"
            stroke-linecap="round" stroke-linejoin="round"${dashAttr}/>
      <polygon
        points="${toCx - ARROW_SIZE},${base} ${toCx},${tip} ${toCx + ARROW_SIZE},${base}"
        fill="${color}"/>`;
    }

    #nodeHTML(node, fontFamily) {
        const ext = isExternal(node.nodeType);
        const fill = node.onError ? 'var(--ctd-color-warning, #d4a72c)' : nodeColor(node.nodeType);
        // a route that only the routes for errors call is a normal box with their border
        const stroke = node.calledOnError ? 'var(--ctd-color-warning, #d4a72c)' : fill;
        const dashAttr = ext ? ' stroke-dasharray="4 3"' : '';

        const stat = this.#metric && node.exchangesTotal > 0
            ? { total: node.exchangesTotal, failed: node.exchangesFailed } : null;

        // Labels start 30px in (icon zone); keep an 8px margin before the right border. When a metric badge is
        // shown in the top-right corner, reserve its measured width on the first line so the label cannot run
        // under it. The sub-label sits lower and never collides with the badge, so it uses the full width.
        let labelMax = NODE_W - 38;
        if (stat) {
            const metricText = stat.failed > 0 ? `${stat.total - stat.failed}  ${stat.failed}` : `${stat.total - stat.failed}`;
            const metricWidth = measureWidth(metricText, 9, fontFamily) ?? 36;
            labelMax = NODE_W - 8 - metricWidth - 6 - 30;
        }
        const fullLabel = node.description ?? (ext ? node.from : node.routeId);
        const label = fitText(fullLabel, labelMax, 11, false, fontFamily);
        // an external system with a description has its protocol below it, as the uri is not in the box
        const describedExt = ext && !!node.description;
        const subLabel = describedExt && node.fromScheme ? fitText(node.fromScheme, NODE_W - 38, 9, false, fontFamily)
            : node.onError ? fitText(node.onError, NODE_W - 38, 9, false, fontFamily)
            : ext ? null : fitText(node.from, NODE_W - 38, 9, true, fontFamily);

        // Only attach a hover tooltip when text was actually trimmed (the label ends with the ellipsis, or the
        // parenthesised sub-label ends with one). Show the full description and the full from-uri.
        // An external system with a description always has one, as its uri is not in the box.
        // A route for errors has where they come from.
        const trimmed = describedExt || !!node.onError || label.endsWith('…') || (!!subLabel && subLabel.endsWith('…)'));
        let titleText = trimmed ? (fullLabel ?? '') : null;
        if (titleText != null && (!ext || describedExt) && node.from) {
            titleText += `\n(${node.from})`;
        }
        if (node.onErrorLines) titleText += `\n${node.onErrorLines.join('\n')}`;
        const title = titleText != null ? `<title>${esc(titleText)}</title>` : '';

        const textX = node.x + 30;
        const baseY = node.y + NODE_H / 2;

        let line1Y, line2Y;
        if (!subLabel) {
            line1Y = baseY + 4;
            line2Y = null;
        } else {
            line1Y = baseY - 2;
            line2Y = baseY + 12;
        }

        return `
      <g role="img" aria-label="${esc(node.routeId)}: ${esc(label)}">
        ${title}
        <rect x="${node.x}" y="${node.y}" width="${NODE_W}" height="${NODE_H}"
              rx="6" ry="6" fill="var(--ctd-node-bg, #ffffff)"/>
        <rect x="${node.x}" y="${node.y}" width="${NODE_W}" height="${NODE_H}"
              rx="6" ry="6"
              fill="${fill}" fill-opacity="${ext ? '0.08' : '0.15'}"
              stroke="${stroke}" stroke-width="1.5"${dashAttr}/>
        <text x="${textX}" y="${line1Y}"
              text-anchor="start" fill="currentColor" font-size="11">
          ${esc(label)}
        </text>
        ${line2Y != null ? `
        <text x="${textX}" y="${line2Y}"
              text-anchor="start" fill="currentColor" font-size="9" opacity="0.7">
          ${esc(subLabel)}
        </text>` : ''}
        ${stat ? `
        <text x="${node.x + NODE_W - 8}" y="${node.y + 12}"
              text-anchor="end" font-size="9">
          <tspan fill="#22c55e">${stat.total - stat.failed}</tspan>${stat.failed > 0
            ? `<tspan dx="4" fill="#ef4444">${stat.failed}</tspan>` : ''}
        </text>` : ''}
        <g transform="translate(${node.x + 10},${node.y + (NODE_H - 14) / 2}) scale(0.5833)"
              fill="none" stroke="${fill}" stroke-width="2.4"
              stroke-linecap="round" stroke-linejoin="round" pointer-events="none">
          ${node.onError ? ICONS['alert-triangle'] : iconFor(node.nodeType, node.fromScheme)}
        </g>
      </g>`;
    }
}

customElements.define('camel-topology-diagram', CamelTopologyDiagram);
