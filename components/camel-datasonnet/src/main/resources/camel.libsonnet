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
// Apache Camel standard library for DataSonnet
// Auto-discovered from the classpath. Import with: local c = import 'camel.libsonnet';
{
  // String helpers
  capitalize(s):: std.asciiUpper(s[0]) + s[1:],
  trim(s):: std.stripChars(s, " \t\n\r"),
  split(s, sep):: std.split(s, sep),
  join(arr, sep):: std.join(sep, arr),
  contains(s, sub):: std.length(std.findSubstr(sub, s)) > 0,
  startsWith(s, prefix):: std.length(s) >= std.length(prefix) && s[:std.length(prefix)] == prefix,
  endsWith(s, suffix):: std.length(s) >= std.length(suffix) && s[std.length(s) - std.length(suffix):] == suffix,
  replace(s, old, new):: std.strReplace(s, old, new),
  lower(s):: std.asciiLower(s),
  upper(s):: std.asciiUpper(s),

  // Collection helpers
  sum(arr):: std.foldl(function(acc, x) acc + x, arr, 0),
  sumBy(arr, f):: std.foldl(function(acc, x) acc + f(x), arr, 0),
  avg(arr):: if std.length(arr) == 0 then null else std.foldl(function(acc, x) acc + x, arr, 0) / std.length(arr),
  first(arr):: if std.length(arr) > 0 then arr[0] else null,
  last(arr):: if std.length(arr) > 0 then arr[std.length(arr) - 1] else null,
  count(arr):: std.length(arr),
  distinct(arr):: std.foldl(
    function(acc, x) if std.member(acc, x) then acc else acc + [x],
    arr, []
  ),
  distinctBy(arr, f):: std.foldl(
    function(acc, x)
      local k = f(x);
      if std.member(acc.keys, k) then acc
      else { keys: acc.keys + [k], items: acc.items + [x] },
    arr, { keys: [], items: [] }
  ).items,
  flatMap(arr, f):: std.flatMap(f, arr),
  // a stable sort by key (std.sort of DataSonnet ignores keyF for an array of numbers or strings)
  sortBy(arr, f)::
    local keyed = [{ k: f(x), x: x } for x in arr];
    std.flattenArrays([[e.x for e in keyed if e.k == k] for k in std.set([e.k for e in keyed])]),
  groupBy(arr, f):: std.foldl(
    function(acc, x)
      local k = f(x);
      acc + (
        if std.objectHas(acc, k)
        then { [k]: acc[k] + [x] }
        else { [k]: [x] }
      ),
    arr, {}
  ),
  min(arr):: std.foldl(function(acc, x) if acc == null || x < acc then x else acc, arr, null),
  max(arr):: std.foldl(function(acc, x) if acc == null || x > acc then x else acc, arr, null),
  zip(a, b):: std.mapWithIndex(function(i, x) [x, b[i]], a),
  take(arr, n):: arr[:n],
  drop(arr, n):: arr[n:],

  // Math helpers
  abs(x):: if x < 0 then -x else x,
  round(x):: std.floor(x + 0.5),

  // Object helpers
  pick(obj, keys):: { [k]: obj[k] for k in keys if std.objectHas(obj, k) },
  omit(obj, keys):: { [k]: obj[k] for k in std.objectFields(obj) if !std.member(keys, k) },
  merge(a, b):: a + b,
  entries(obj):: [{ key: k, value: obj[k] } for k in std.objectFields(obj)],
  fromEntries(arr):: { [e.key]: e.value for e in arr },
  keys(obj):: std.objectFields(obj),
  values(obj):: [obj[k] for k in std.objectFields(obj)],

  // XML helpers (for the keys of the default DataSonnet XML reader: '~' order, '@' attributes, '$' text)
  //
  // The reader gives an element that repeats under the same name as an array, but a single one as an object.
  // asArray(x) is always an array: [] for null, [x] for an object or a value, x itself for an array.
  asArray(x):: if x == null then [] else if std.isArray(x) then x else [x],
  // The value of something read from XML without the keys the reader adds: the order ('~') and the namespace
  // declarations ('@xmlns') are dropped, the text of mixed content ('$1', '#2', ...) is one text, and an element
  // without attributes and child elements is its text (null when empty). An element with attributes keeps them
  // ('@name') and its text in '$'.
  xmlValue(x)::
    // a text segment of mixed content: '$' or '#' and its position ('$1', '#2'); other keys such as '$ref' are fields
    local isSegment(k) = std.length(k) > 1 && (std.startsWith(k, '$') || std.startsWith(k, '#'))
                         && std.all([std.member('0123456789', ch) for ch in std.stringChars(k[1:])]);
    if std.isArray(x) then std.map($.xmlValue, x)
    else if !std.isObject(x) then x
    // without '~' it is not an XML element (the document, or JSON): all its keys are fields
    else if !std.objectHas(x, '~') then { [k]: $.xmlValue(x[k]) for k in std.objectFields(x) }
    else
      local fields = std.objectFields(x);
      local attrs = [k for k in fields if std.startsWith(k, '@') && k != '@xmlns'];
      // in document order: sorted as numbers, so '$10' follows '$9' (std.sort ignores keyF for strings)
      local segmentKeys = [k for k in fields if isSegment(k)];
      local segments = [k for n in std.sort([std.parseInt(k[1:]) for k in segmentKeys])
                        for k in segmentKeys if std.parseInt(k[1:]) == n];
      local children = [k for k in fields
                        if k != '~' && k != '$' && !isSegment(k) && !std.startsWith(k, '@')];
      local text = if std.objectHas(x, '$') then x['$']
                   else if std.length(segments) > 0 then std.join('', [x[k] for k in segments])
                   else null;
      if std.length(attrs) == 0 && std.length(children) == 0 then (if text == '' then null else text)
      else { [k]: x[k] for k in attrs }
           + { [k]: $.xmlValue(x[k]) for k in children }
           + (if text == null || text == '' then {} else { '$': text }),
}
