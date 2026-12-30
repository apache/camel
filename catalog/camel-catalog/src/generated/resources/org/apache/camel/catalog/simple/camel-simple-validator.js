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

// ============================================================================
// Apache Camel Simple Language Validator
//
// A self-contained JavaScript validator for the Camel Simple expression
// language. Works in any browser or Node.js — no Java backend needed.
//
// The catalog data (FUNCTIONS, OPERATORS) is AUTO-GENERATED from simple.json.
// The Maven build regenerates the catalog data section on each build.
// ============================================================================

// === AUTO-GENERATED CATALOG DATA — do not edit by hand ===

const FUNCTIONS = {
  'abs': true,
  'assert': true,
  'a2a': true,
  'attachment': true,
  'attachments': true,
  'attachmentsContent': true,
  'attachmentsContentAs': true,
  'attachmentsContentAsText': true,
  'attachmentsHeader': true,
  'attachmentsHeaderAs': true,
  'attachmentsKeys': true,
  'attachmentsSize': true,
  'average': true,
  'base64Decode': true,
  'base64Encode': true,
  'bean': true,
  'body': true,
  'bodyAs': true,
  'bodyOneLine': true,
  'bodyType': true,
  'camelContext': true,
  'camelId': true,
  'canonicalXml': true,
  'capitalize': true,
  'ceil': true,
  'clearAttachments': true,
  'collate': true,
  'compact': true,
  'concat': true,
  'convertTo': true,
  'contains': true,
  'date': true,
  'date-with-timezone': true,
  'distinct': true,
  'empty': true,
  'env': true,
  'escape': true,
  'exchange': true,
  'exchangeId': true,
  'exchangeProperty': true,
  'exception': true,
  'filter': true,
  'forEach': true,
  'floor': true,
  'round': true,
  'fromRouteId': true,
  'function': true,
  'hash': true,
  'header': true,
  'headerAs': true,
  'headers': true,
  'hostname': true,
  'logExchange': true,
  'htmlClean': true,
  'htmlDecode': true,
  'htmlParse': true,
  'id': true,
  'iif': true,
  'isAlpha': true,
  'isAlphaNumeric': true,
  'isEmpty': true,
  'isNumeric': true,
  'isValidJson': true,
  'isValidXml': true,
  'jq': true,
  'semantic': true,
  'jsonpath': true,
  'join': true,
  'length': true,
  'list': true,
  'listAdd': true,
  'listRemove': true,
  'load': true,
  'lowercase': true,
  'mandatoryBodyAs': true,
  'map': true,
  'mapAdd': true,
  'mapRemove': true,
  'max': true,
  'messageAs': true,
  'messageHistory': true,
  'messageTimestamp': true,
  'min': true,
  'newEmpty': true,
  'normalizeWhitespace': true,
  'not': true,
  'null': true,
  'originalBody': true,
  'pad': true,
  'pretty': true,
  'prettyBody': true,
  'sort': true,
  'toPrettyJson': true,
  'toPrettyJsonBody': true,
  'toJson': true,
  'toJsonBody': true,
  'properties': true,
  'propertiesExist': true,
  'quote': true,
  'random': true,
  'range': true,
  'ref': true,
  'replace': true,
  'reverse': true,
  'routeGroup': true,
  'routeId': true,
  'safeQuote': true,
  'setAttachment': true,
  'setHeader': true,
  'setVariable': true,
  'shuffle': true,
  'simpleJsonpath': true,
  'size': true,
  'skip': true,
  'split': true,
  'stepId': true,
  'stripXmlComments': true,
  'stripXmlDeclaration': true,
  'stripXmlNamespaces': true,
  'substring': true,
  'substringAfter': true,
  'substringBefore': true,
  'substringBetween': true,
  'sum': true,
  'sys': true,
  'threadId': true,
  'threadName': true,
  'throwException': true,
  'trim': true,
  'type': true,
  'kindOfType': true,
  'unescape': true,
  'unquote': true,
  'uppercase': true,
  'uuid': true,
  'val': true,
  'variable': true,
  'variableAs': true,
  'variables': true,
  'xpath': true
};

const OPERATORS = {
  '==': { kind: 'binary', description: 'Tests equality between left and right operand values. Camel will coerce the right operand type to match the left.' },
  'equalsIgnoreCase': { kind: 'binary', description: 'Tests equality between left and right operand values, ignoring case for string comparison.' },
  '=~': { kind: 'binary', description: 'Tests whether the right operand, a regular expression, matches a part of the left operand, as =~ does in Groovy, Perl, Ruby and Bash.' },
  '!=~': { kind: 'binary', description: 'Tests whether the right operand, a regular expression, matches no part of the left operand. Also written as !~, as in Perl and Ruby.' },
  '!~': { kind: 'binary', description: 'The same as !=~: the right operand, a regular expression, matches no part of the left operand, written as in Perl and Ruby.' },
  '==~': { kind: 'binary', description: 'Tests whether the right operand, a regular expression, matches the whole left operand, as ==~ does in Groovy. The same as regex.' },
  '>': { kind: 'binary', description: 'Tests whether the left operand is greater than the right operand.' },
  '>=': { kind: 'binary', description: 'Tests whether the left operand is greater than or equal to the right operand.' },
  '<': { kind: 'binary', description: 'Tests whether the left operand is less than the right operand.' },
  '<=': { kind: 'binary', description: 'Tests whether the left operand is less than or equal to the right operand.' },
  '!=': { kind: 'binary', description: 'Tests inequality between left and right operand values.' },
  '!equalsIgnoreCase': { kind: 'binary', description: 'Tests inequality between left and right operand values, ignoring case for string comparison.' },
  'contains': { kind: 'binary', description: 'Tests whether the left operand string contains the right operand string.' },
  '!contains': { kind: 'binary', description: 'Tests whether the left operand string does not contain the right operand string.' },
  'containsIgnoreCase': { kind: 'binary', description: 'Tests whether the left operand string contains the right operand string, ignoring case.' },
  '!containsIgnoreCase': { kind: 'binary', description: 'Tests whether the left operand string does not contain the right operand string, ignoring case.' },
  'regex': { kind: 'binary', description: 'Tests whether the left operand matches the right operand as a regular expression. The whole value must match, as with Java\'s String.matches; =~ matches a part of it.' },
  '!regex': { kind: 'binary', description: 'Tests whether the left operand does not match the right operand as a regular expression.' },
  'in': { kind: 'binary', description: 'Tests whether the left operand is in a set of values: a comma-separated text, or a list in parentheses as in Python and SQL, or in brackets as in Groovy and Python. Text values in a list are quoted.' },
  '!in': { kind: 'binary', description: 'Tests whether the left operand is not in a set of values: a comma-separated text, or a list in parentheses as in Python and SQL, or in brackets as in Groovy and Python. Also written as not in.' },
  'not in': { kind: 'binary', description: 'The same as !in, written as in Python and SQL.' },
  'is': { kind: 'binary', description: 'Tests whether the left operand is an instance of the right operand type (Java classname or short name).' },
  '!is': { kind: 'binary', description: 'Tests whether the left operand is not an instance of the right operand type.' },
  'range': { kind: 'binary', description: 'Tests whether the left operand is within the numeric range specified by \'from..to\'.' },
  '!range': { kind: 'binary', description: 'Tests whether the left operand is not within the numeric range specified by \'from..to\'.' },
  'startsWith': { kind: 'binary', description: 'Tests whether the left operand string starts with the right operand string.' },
  '!startsWith': { kind: 'binary', description: 'Tests whether the left operand string does not start with the right operand string.' },
  'endsWith': { kind: 'binary', description: 'Tests whether the left operand string ends with the right operand string.' },
  '!endsWith': { kind: 'binary', description: 'Tests whether the left operand string does not end with the right operand string.' },
  'equals': { kind: 'binary', description: 'Tests whether the left operand string equals the right operand string, compared as text without numeric coercion.' },
  '!equals': { kind: 'binary', description: 'Tests whether the left operand string does not equal the right operand string, compared as text without numeric coercion.' },
  '++': { kind: 'unary', description: 'Increments the numeric value by one. Must immediately follow a function closing brace.' },
  '--': { kind: 'unary', description: 'Decrements the numeric value by one. Must immediately follow a function closing brace.' },
  '!': { kind: 'logical', description: 'Logical NOT. Negates the function, or the group in parentheses, that follows it, answering the opposite of what that function answers as a predicate: a value that is not null and not false is true. Written directly in front of the function, in a predicate only: in an expression a ! is text, as in Hello ${body}! Also written as not, with a space.' },
  'not': { kind: 'logical', description: 'The word for !, as Python and SQL write it, with a space after it.' },
  '&&': { kind: 'logical', description: 'Logical AND. Both left and right predicates must evaluate to true. Also written as and. && binds tighter than ||, and parentheses group: a || b && c is a || (b && c).' },
  'and': { kind: 'logical', description: 'The word for &&, as Python and SQL write it.' },
  '||': { kind: 'logical', description: 'Logical OR. At least one of the left or right predicates must evaluate to true. Also written as or.' },
  'or': { kind: 'logical', description: 'The word for ||, as Python and SQL write it.' },
  '? :': { kind: 'ternary', description: 'Ternary conditional operator. Evaluates the predicate and returns trueValue if true, falseValue if false. Requires spaces around both ? and : tokens.' },
  '~>': { kind: 'chain', description: 'Pipes the result of the left expression as input body to the right expression. Use $param in the right expression to reference the piped value explicitly.' },
  '?~>': { kind: 'chain', description: 'Null-safe chain operator. Same as ~> but stops chaining and returns null if the left expression evaluates to null.' },
  '?:': { kind: 'other', description: 'Elvis operator (null-coalescing). Returns the left operand if it is not null/empty, otherwise returns the right operand as a fallback value.' },
  ':=': { kind: 'init', description: 'Assigns a local variable in the init block at the top of an expression ($init{ ... }init$), computed once and used in the expression as ${name}. Each statement ends with a semicolon and a new line.' },
  '~:=': { kind: 'init', description: 'Declares a local custom function in the init block at the top of an expression ($init{ ... }init$), usually as a chain of functions on the input, called as ${name()} (the message body as input), ${name(exp)} (an explicit input) or from another function as ${function(name)}. Each statement ends with a semicolon and a new line.' }
};



// ========================================================================
// Tokenizer
// ========================================================================

function tokenize(input) {
  const tokens = [];
  let i = 0;
  const len = input.length;
  // inside ${ } a backslash is text, as in ${body.replace('\\', '/')} (CAMEL-28480)
  let depth = 0;

  while (i < len) {
    // Function start: ${ or $simple{
    if (input[i] === '$' && i + 1 < len && input[i + 1] === '{') {
      depth++;
      tokens.push({ type: 'functionStart', value: '${', start: i, end: i + 2 });
      i += 2;
      continue;
    }
    if (input.startsWith('$simple{', i)) {
      depth++;
      tokens.push({ type: 'functionStart', value: '$simple{', start: i, end: i + 8 });
      i += 8;
      continue;
    }

    // Function end
    if (input[i] === '}') {
      if (depth > 0) depth--;
      tokens.push({ type: 'functionEnd', value: '}', start: i, end: i + 1 });
      i += 1;
      continue;
    }

    // Escape sequences
    if (input[i] === '\\' && i + 1 < len && depth === 0) {
      const next = input[i + 1];
      tokens.push({ type: 'escape', value: '\\' + next, start: i, end: i + 2 });
      i += 2;
      continue;
    }

    // Single quote
    if (input[i] === "'") {
      tokens.push({ type: 'singleQuote', value: "'", start: i, end: i + 1 });
      i += 1;
      continue;
    }

    // Double quote
    if (input[i] === '"') {
      tokens.push({ type: 'doubleQuote', value: '"', start: i, end: i + 1 });
      i += 1;
      continue;
    }

    // Whitespace
    if (input[i] === ' ' || input[i] === '\t' || input[i] === '\n' || input[i] === '\r') {
      let start = i;
      while (i < len && (input[i] === ' ' || input[i] === '\t' || input[i] === '\n' || input[i] === '\r')) {
        i++;
      }
      tokens.push({ type: 'whitespace', value: input.substring(start, i), start, end: i });
      continue;
    }

    // Text (everything else — accumulated into runs); a $ that starts no function is text, as in '^a..$'
    let start = i;
    if (input[i] === '$') {
      i++;
    }
    if (input[i] === '\\') {
      i++;
    }
    while (i < len && input[i] !== '$' && input[i] !== '}' && input[i] !== '\\' &&
           input[i] !== "'" && input[i] !== '"' &&
           input[i] !== ' ' && input[i] !== '\t' && input[i] !== '\n' && input[i] !== '\r') {
      i++;
    }
    if (i > start) {
      tokens.push({ type: 'text', value: input.substring(start, i), start, end: i });
    }
  }

  return tokens;
}

// ========================================================================
// Validator
// ========================================================================

function findClosestFunction(name) {
  const names = Object.keys(FUNCTIONS);
  let best = null;
  let bestDist = Infinity;
  for (const fn of names) {
    const d = levenshtein(name.toLowerCase(), fn.toLowerCase());
    if (d < bestDist && d <= 3) {
      bestDist = d;
      best = fn;
    }
  }
  return best;
}

function levenshtein(a, b) {
  const m = a.length, n = b.length;
  if (m === 0) return n;
  if (n === 0) return m;
  const dp = Array.from({ length: m + 1 }, () => new Array(n + 1).fill(0));
  for (let i = 0; i <= m; i++) dp[i][0] = i;
  for (let j = 0; j <= n; j++) dp[0][j] = j;
  for (let i = 1; i <= m; i++) {
    for (let j = 1; j <= n; j++) {
      dp[i][j] = a[i-1] === b[j-1]
        ? dp[i-1][j-1]
        : 1 + Math.min(dp[i-1][j], dp[i][j-1], dp[i-1][j-1]);
    }
  }
  return dp[m][n];
}

function extractBaseName(content) {
  // in.body and in.header are the older names of body and header, which Camel still reads
  let text = content.trim();
  if (/^in\.(body|header|headers)\b/.test(text)) {
    text = text.substring(3);
  }
  if (text.startsWith('$')) {
    return text;
  }
  // the name ends where a field, a method, an index, an option, an operator or a space starts:
  // body.size(), header[foo], body?.length(), file:name, body == 'x' (CAMEL-28480)
  const m = /^[A-Za-z_][\w-]*/.exec(text);
  return m ? m[0] : text;
}

// The ( ) and [ ] in a function are balanced, outside quotes: ${header.foo[bar} is not (CAMEL-28480)
function checkFunctionBrackets(content, blockStart, blockEnd, diagnostics) {
  const stack = [];
  for (let i = 0; i < content.length; i++) {
    const ch = content[i];
    if (ch === "'" || ch === '"') {
      const end = content.indexOf(ch, i + 1);
      if (end < 0) return;
      i = end;
    } else if (ch === '(' || ch === '[') {
      stack.push(ch);
    } else if (ch === ')' || ch === ']') {
      const open = stack.pop();
      if (open !== (ch === ')' ? '(' : '[')) {
        diagnostics.push({ severity: 'error', message: `${ch} has no ${ch === ')' ? '(' : '['} to close in \${${content}}`,
          start: blockStart, end: blockEnd });
        return;
      }
    }
  }
  if (stack.length > 0) {
    const open = stack[stack.length - 1];
    diagnostics.push({ severity: 'error', message: `${open} has no ending ${open === '(' ? ')' : ']'} in \${${content}}`,
      start: blockStart, end: blockEnd });
  }
}

// Which characters are outside quotes, brackets, parentheses and nested functions
function topLevel(text) {
  const answer = [];
  let quote = null;
  let depth = 0;
  for (const ch of text.split('')) {
    let top = false;
    if ((ch === "'" || ch === '"') && (quote === null || quote === ch)) {
      quote = quote === null ? ch : null;
    } else if (quote === null && '([{'.includes(ch)) {
      depth++;
    } else if (quote === null && ')]}'.includes(ch)) {
      depth--;
    } else {
      top = quote === null && depth === 0;
    }
    answer.push(top);
  }
  return answer;
}

const NUMBER = '(?:\\d+(?:\\.\\d+)?|\\.\\d+)(?:[eE]\\d+)?[LlDdFf]?';
const SPACED_ARITHMETIC = new RegExp('\\s+(?:\\*\\*|[-+*/%]=?)\\s*(?:[-+]?' + NUMBER
  + '(?=[+*\\s]|$)|\\$\\{|[(\'"]|body(?=\\s|$)|(\\w+)[.(\\[])', 'y');
const GLUED_ARITHMETIC = new RegExp('[+*](?:' + NUMBER + '(?=[-+*/%\\s]|$)|\\$\\{|body$|(\\w+)[.(\\[])|[-+*/%]=?\\s+'
  + NUMBER + '(?=\\s|$)|(?:\\+\\+|--)$', 'y');

// Names from older Camel versions or other languages, which SimpleSyntaxHints.ALIASES of the Java parser knows too
const ALIASES = ['property', 'var', 'prop', 'json', 'upper', 'toUpperCase', 'lower', 'toLowerCase', 'padding', 'now',
  'timestamp', 'avg', 'count'];

function isKnownFunction(name) {
  return name in FUNCTIONS || ALIASES.includes(name);
}

// The index where arithmetic starts, as SimpleSyntaxHints.arithmeticIndex of the Java parser finds it, or -1
function arithmeticIndex(text) {
  const top = topLevel(text);
  let before = ' ';
  for (let i = 0; i < text.length; i++) {
    const space = /\s/.test(text[i]);
    const operator = '+-*/%'.includes(text[i]);
    if (top[i] && operator && (before === ')' || before === ']')) {
      // a name cannot go on after a closing parenthesis or bracket: ${sum(1,2)-1}
      return i;
    }
    if (top[i] && (operator || (space && i > 0 && !/\s/.test(text[i - 1])))) {
      const pattern = space ? SPACED_ARITHMETIC : GLUED_ARITHMETIC;
      pattern.lastIndex = i;
      const m = pattern.exec(text);
      if (m && (m[1] === undefined || isKnownFunction(m[1]))) return i;
    }
    if (!space) before = text[i];
  }
  return -1;
}

// Simple has no arithmetic: ${header.x + 1} would read a header of that name, and ${sum(1,2) + 1} would leave out the
// text after the parenthesis, so Camel refuses them (CAMEL-28680). The message for one side of an operator, or null.
function arithmeticHint(part) {
  if (hasPrefix(part)) return null;
  const at = arithmeticIndex(part);
  if (at <= 0) return null;
  const head = part.substring(0, at).trim();
  const known = head.startsWith('${') || isKnownFunction(extractBaseName(head));
  // the name is unknown too, which is another message
  if (!known && /^[\w\s]+$/.test(head)) return null;
  const fn = !known ? '${header.x}' : head.startsWith('${') ? head : '${' + head + '}';
  const increment = /^\s*(\+\+|--)$/.exec(part.substring(at));
  if (known && increment) {
    return `${increment[1]} is written right after the closing brace of the function: ${fn}${increment[1]}`;
  }
  return `simple has no arithmetic operators (+ - * / %): \${sum(${fn},1)} adds and \${sum(${fn},-1)} subtracts; `
    + 'compute any other value in another language, such as groovy';
}

// The text after a prefix is its own syntax: ${date:now - 1h:yyyy}, but in ${header:x} it is a name
function hasPrefix(text) {
  const prefix = /^(?:in\.)?([A-Za-z_][\w-]*):/.exec(text);
  return prefix !== null && !/^(headers?|variables?|exchangeProperty)$/.test(prefix[1]);
}

// The message for arithmetic in the text of a function, or null: each side of an operator, each value of a ternary and
// what is in a group is checked on its own
function findArithmetic(content) {
  if (hasPrefix(content)) return null;
  const top = topLevel(content);
  const parts = [];
  let from = 0;
  let word = 0;
  let ternary = false;
  for (let i = 0; i < content.length; i++) {
    if (!top[i] || !/\s/.test(content[i])) continue;
    const operator = content.substring(word, i);
    if (operator === '?:') {
      parts.push(content.substring(from, word));
      from = content.length;
      break;
    }
    if (operator === '?' || (ternary && operator === ':') || operator === 'and' || operator === 'or'
        || findBinaryOperator(operator) || operator === '&&' || operator === '||') {
      parts.push(content.substring(from, word));
      from = i + 1;
      if (operator === '?') {
        // a value with a nested function may be plain text
        if (content.includes('${')) {
          from = content.length;
          break;
        }
        ternary = true;
      }
    }
    word = i + 1;
  }
  parts.push(content.substring(from));
  for (const part of parts) {
    const side = part.trim().replace(/^!\s*/, '');
    // a value of a ternary in quotes is text, whatever is in it
    if (ternary && /^(['"])[\s\S]*\1$/.test(side)) continue;
    // a group: the first closing parenthesis at the top level is the last character
    const group = side.startsWith('(') && side.endsWith(')') && !topLevel(side).includes(true)
      && topLevel(side.slice(1, -1)).some(Boolean);
    const message = group ? findArithmetic(side.slice(1, -1).trim()) : arithmeticHint(side);
    if (message) return message;
  }
  return null;
}

function isKnownOperator(word) {
  return word in OPERATORS;
}

function findBinaryOperator(text) {
  const binaryOps = Object.entries(OPERATORS)
    .filter(([, op]) => op.kind === 'binary')
    .map(([sym]) => sym)
    .sort((a, b) => b.length - a.length);
  for (const op of binaryOps) {
    if (text === op) return op;
  }
  return null;
}

function validate(input, mode) {
  if (mode === undefined) mode = 'expression';
  // an $init{ ... }init$ block sets variables before the expression; the variables are checked by Camel (CAMEL-28480)
  const init = /^\s*\$init\{[\s\S]*?\}init\$/.exec(input);
  if (init) {
    input = ' '.repeat(init[0].length) + input.substring(init[0].length);
  }
  const diagnostics = [];
  const tokens = tokenize(input);

  // Track delimiter balancing
  let functionDepth = 0;
  const functionStarts = [];
  let inSingleQuote = false;
  let singleQuoteStart = -1;
  let inDoubleQuote = false;
  let doubleQuoteStart = -1;

  // Collect function contents for validation
  const functionBlocks = [];
  let currentFunctionStart = -1;
  let currentFunctionTokenStart = -1;

  for (let t = 0; t < tokens.length; t++) {
    const tok = tokens[t];

    if (tok.type === 'singleQuote' && !inDoubleQuote) {
      if (inSingleQuote) {
        inSingleQuote = false;
      } else {
        inSingleQuote = true;
        singleQuoteStart = tok.start;
      }
      continue;
    }

    if (tok.type === 'doubleQuote' && !inSingleQuote) {
      if (inDoubleQuote) {
        inDoubleQuote = false;
      } else {
        inDoubleQuote = true;
        doubleQuoteStart = tok.start;
      }
      continue;
    }

    // Inside quotes, only check for unmatched function braces
    if (inSingleQuote || inDoubleQuote) {
      if (tok.type === 'functionStart') {
        functionDepth++;
        functionStarts.push(tok.start);
        currentFunctionStart = tok.start;
        currentFunctionTokenStart = t;
      } else if (tok.type === 'functionEnd') {
        if (functionDepth > 0) {
          functionDepth--;
          const fnStart = functionStarts.pop();
          const fnContent = input.substring(fnStart + 2, tok.start);
          functionBlocks.push({ content: fnContent, start: fnStart, end: tok.end });
        }
      }
      continue;
    }

    if (tok.type === 'functionStart') {
      functionDepth++;
      functionStarts.push(tok.start);
      currentFunctionStart = tok.start;
      currentFunctionTokenStart = t;
    } else if (tok.type === 'functionEnd') {
      if (functionDepth > 0) {
        functionDepth--;
        const fnStart = functionStarts.pop();
        const fnContent = input.substring(fnStart + (input.startsWith('$simple{', fnStart) ? 8 : 2), tok.start);
        functionBlocks.push({ content: fnContent, start: fnStart, end: tok.end });
      } else {
        diagnostics.push({
          severity: 'warning',
          message: "Unexpected '}' without matching '${' (Camel reads it as text)",
          start: tok.start,
          end: tok.end
        });
      }
    }

    // Validate escape sequences
    if (tok.type === 'escape') {
      const escaped = tok.value[1];
      if (!['n', 't', 'r', '}', '\\', "'", '"'].includes(escaped)) {
        diagnostics.push({
          severity: 'warning',
          message: `Unusual escape sequence '\\${escaped}'`,
          start: tok.start,
          end: tok.end
        });
      }
    }
  }

  // Check for unclosed delimiters
  if (functionDepth > 0) {
    const unclosedStart = functionStarts[functionStarts.length - 1];
    diagnostics.push({
      severity: 'error',
      message: "'${' has no closing '}'",
      start: unclosedStart,
      end: unclosedStart + 2
    });
  }

  if (inSingleQuote) {
    diagnostics.push({
      severity: 'error',
      message: "Single quote has no closing quote",
      start: singleQuoteStart,
      end: singleQuoteStart + 1
    });
  }

  if (inDoubleQuote) {
    diagnostics.push({
      severity: 'error',
      message: "Double quote has no closing quote",
      start: doubleQuoteStart,
      end: doubleQuoteStart + 1
    });
  }

  // Validate function names
  for (const block of functionBlocks) {
    validateFunction(block.content, block.start, block.end, diagnostics);
  }

  // Validate predicate structure
  if (mode === 'predicate') {
    validatePredicate(input, tokens, diagnostics);
  }

  return {
    valid: diagnostics.filter(d => d.severity === 'error').length === 0,
    diagnostics
  };
}

function validateFunction(content, blockStart, blockEnd, diagnostics) {
  // A predicate inside ${ } may start with a ! that negates it, or with a ( that groups a part of it,
  // as in ${!body.isEmpty()} or ${(header.a == 'x' || header.b == 'x') && header.c == 'x'}:
  // the function name comes after them
  const name = content.replace(/^[\s!(]+/, '');
  // Handle nested functions — only validate the outermost name
  const baseName = extractBaseName(name);

  if (!baseName || baseName.length === 0) {
    diagnostics.push({
      severity: 'error',
      message: "Empty function reference '${}' ",
      start: blockStart,
      end: blockEnd
    });
    return;
  }

  const arithmetic = findArithmetic(content.trim());
  if (arithmetic) {
    diagnostics.push({ severity: 'error', message: arithmetic, start: blockStart, end: blockEnd });
  }

  // Skip validation for contents that start with ${ (nested function as argument)
  if (baseName.startsWith('$')) {
    return;
  }

  checkFunctionBrackets(content, blockStart, blockEnd, diagnostics);

  // headerAs, variableAs and exchangePropertyAs take a name and a type, separated by a comma
  const as = /^(headerAs|variableAs|exchangePropertyAs)\(([^)]*)\)(.*)$/.exec(content.trim());
  if (as && (as[2].split(',').length !== 2 || as[3].length > 0)) {
    diagnostics.push({ severity: 'error', message: `Valid syntax: \${${as[1]}(key, type)} was: ${content.trim()}`,
      start: blockStart, end: blockEnd });
  }

  // Check if function name is known (file: is the file language's, which simple also reads)
  if (!(baseName in FUNCTIONS) && baseName !== 'file') {
    const suggestion = findClosestFunction(baseName);
    const msg = suggestion
      ? `Unknown function '${baseName}', did you mean '${suggestion}'?`
      : `Unknown function '${baseName}'`;
    diagnostics.push({
      severity: 'error',
      message: msg,
      start: blockStart,
      end: blockEnd,
      suggestion
    });
  }
}

function validatePredicate(input, tokens, diagnostics) {
  // Build a simplified structure: segments separated by operators
  // We look for operator tokens in the non-quoted, non-function text
  const segments = [];
  let current = '';
  let currentStart = 0;
  let depth = 0;
  let inQuote = false;
  let quoteChar = null;

  for (let i = 0; i < input.length; i++) {
    const ch = input[i];

    // Track quote state
    if ((ch === "'" || ch === '"') && depth === 0) {
      if (!inQuote) {
        inQuote = true;
        quoteChar = ch;
      } else if (ch === quoteChar) {
        inQuote = false;
        quoteChar = null;
      }
      current += ch;
      continue;
    }

    if (inQuote) {
      current += ch;
      continue;
    }

    // Track function depth
    if (ch === '$' && i + 1 < input.length && input[i + 1] === '{') {
      depth++;
      current += '${';
      i++;
      continue;
    }
    if (ch === '}') {
      if (depth > 0) depth--;
      current += '}';
      continue;
    }

    // Outside functions and quotes — check for operators
    if (depth === 0) {
      let rest = input.substring(i).trimStart();
      let skipWs = input.substring(i).length - rest.length;
      let opMatch = null;

      // Check all binary/logical operators (longest match first)
      const allOps = Object.entries(OPERATORS)
        .filter(([, op]) => op.kind === 'binary' || op.kind === 'logical')
        .map(([sym]) => sym)
        .concat(DEPRECATED_OPERATORS)
        .sort((a, b) => b.length - a.length);

      for (const op of allOps) {
        if (rest.startsWith(op) && (rest.length === op.length || /\s/.test(rest[op.length]))) {
          opMatch = op;
          break;
        }
      }

      let opKind = opMatch ? (OPERATORS[opMatch] ? OPERATORS[opMatch].kind : 'binary') : null;
      let opLength = opMatch ? opMatch.length : 0;
      if (opMatch === 'not') {
        // not followed by a comparison is one operator, the deprecated form of its ! version:
        // not contains, not regex, not range, not is
        const after = rest.substring(3);
        const afterOp = after.trimStart();
        for (const op of allOps) {
          if (OPERATORS[op] && OPERATORS[op].kind === 'binary' && DEPRECATED_OPERATORS.includes('not ' + op)
              && afterOp.startsWith(op) && (afterOp.length === op.length || /\s/.test(afterOp[op.length]))) {
            opMatch = 'not ' + op;
            opKind = 'binary';
            opLength = 3 + (after.length - afterOp.length) + op.length;
            break;
          }
        }
      }

      if (opMatch && (/\s/.test(ch) || current.trim().length === 0)) {
        // Found an operator — save the left segment
        if (current.trim().length > 0) {
          segments.push({ type: 'operand', value: current.trim(), start: currentStart });
        }
        const opStart = i + skipWs;
        segments.push({ type: 'operator', value: opMatch, start: opStart, kind: opKind });
        i = opStart + opLength;
        current = '';
        currentStart = i;
        continue;
      }
    }

    current += ch;
  }

  if (current.trim().length > 0) {
    segments.push({ type: 'operand', value: current.trim(), start: currentStart });
  }

  // Check for misspelled word operators between operands
  const wordOperators = Object.keys(OPERATORS).filter(op => /^[a-zA-Z!]/.test(op));
  for (let s = 0; s < segments.length; s++) {
    const seg = segments[s];
    if (seg.type === 'operand') {
      const words = seg.value.split(/\s+/);
      for (const word of words) {
        if (word.length >= 2 && /^!?[a-zA-Z]+$/.test(word) && !findBinaryOperator(word)) {
          for (const op of wordOperators) {
            if (levenshtein(word.toLowerCase(), op.toLowerCase()) <= 2 && word.toLowerCase() !== op.toLowerCase()) {
              diagnostics.push({
                severity: 'warning',
                message: `'${word}' looks like a misspelled operator, did you mean '${op}'?`,
                start: seg.start + seg.value.indexOf(word),
                end: seg.start + seg.value.indexOf(word) + word.length,
                suggestion: op
              });
              break;
            }
          }
        }
      }
    }
  }

  // not or ! after an operand: ${a} not startsWith 'x' is ${a} !startsWith 'x' (CAMEL-28481)
  for (let s = 1; s < segments.length; s++) {
    const seg = segments[s];
    if (seg.type === 'operator' && (seg.value === 'not' || seg.value === '!') && segments[s - 1].type === 'operand') {
      const next = segments[s + 1];
      const nextWord = next ? next.value.split(/\s+/)[0] : '';
      const hint = operatorHint(seg.value, nextWord);
      diagnostics.push({
        severity: 'error',
        message: hint || `Unknown operator ${seg.value}: ! (or not) negates a function or a group in parentheses and is written in front of it, e.g. !\${body.isEmpty()} or not (\${header.a} == 'x'); a comparison negates its operator instead, e.g. != or !contains`,
        start: seg.start,
        end: seg.start + seg.value.length
      });
      return;
    }
  }

  // Validate operator usage
  for (let s = 0; s < segments.length; s++) {
    const seg = segments[s];
    if (seg.type === 'operator') {
      if (seg.kind === 'binary' || seg.kind === 'logical') {
        // Check for LHS (not and ! negate what follows them, and have none)
        const prev = s > 0 ? segments[s - 1] : null;
        const prefix = isNegation(seg);
        if (!prefix && (!prev || prev.type !== 'operand')) {
          diagnostics.push({
            severity: 'error',
            message: `Operator '${seg.value}' has no left-hand side operand`,
            start: seg.start,
            end: seg.start + seg.value.length
          });
        }
        // Check for RHS: the right side of a logical operator may start with not or !, as in a and not b
        const next = s + 1 < segments.length ? segments[s + 1] : null;
        const nextIsPrefix = next && isNegation(next);
        if (nextIsPrefix && seg.kind === 'binary') {
          diagnostics.push({
            severity: 'error',
            message: seg.value === 'is'
              ? "Binary operator is does not accept not on the right hand side: write !is null, as Python writes is not None and SQL is not null"
              : `Binary operator ${seg.value} does not accept ${next.value} on the right hand side: a comparison is negated with ! in front of its operator`,
            start: next.start,
            end: next.start + next.value.length
          });
        }
        // the right side of a logical operator may start with not or !, as in a and not b
        if (!nextIsPrefix && (!next || next.type !== 'operand')) {
          diagnostics.push({
            severity: 'error',
            message: `Operator '${seg.value}' has no right-hand side operand`,
            start: seg.start,
            end: seg.start + seg.value.length
          });
        }
      }
    }
  }

  if (!diagnostics.some(d => d.severity === 'error')) {
    checkOperands(input, segments, diagnostics);
  }
}

// ========================================================================
// Operands: each is one value, as the Java parser reads it (CAMEL-28480)
// ========================================================================

// The operators of other languages a model writes, and what Simple writes; the Java parser
// (SimpleSyntaxHints) gives the same hints (CAMEL-28481)
const FOREIGN_OPERATORS = {
  'matches': "Simple writes matches as regex (the whole value matches) or =~ (a part of the value matches): write ${...} regex 'DK|SE'",
  '!matches': "Simple writes it as !regex (the whole value) or !~ (a part of the value): write ${...} !regex 'DK|SE'",
  'like': "Simple has no like with % and _: write regex 'DK.*', startsWith 'DK', endsWith 'DK' or contains 'DK'",
  '!like': "Simple has no like with % and _: write !regex 'DK.*', !startsWith 'DK', !endsWith 'DK' or !contains 'DK'",
  'ilike': "Simple has no like with % and _: write =~ '(?i)^DK' or containsIgnoreCase 'dk'",
  'eq': "write == (eq is Perl's)",
  'ne': "write != (ne is Perl's)",
  'lt': "write < (lt is Perl's)",
  'le': "write <= (le is Perl's)",
  'gt': "write > (gt is Perl's)",
  'ge': "write >= (ge is Perl's)",
  'between': "write range: ${header.n} range '1..5' is between 1 and 5, both included",
  'isnull': "write is null: ${header.a} is null",
  'isnotnull': "write !is null: ${header.a} !is null",
  'isempty': "write ${header.a.isEmpty()}, or ${header.a} == ''"
};
const FOREIGN_NEGATED = {
  'matches': "Simple writes not matches as !regex (the whole value) or !~ (a part of the value): write ${...} !regex 'DK|SE'",
  'like': "Simple has no like with % and _: write !regex 'DK.*', !startsWith 'DK', !endsWith 'DK' or !contains 'DK'",
  'between': "write !range: ${header.n} !range '1..5'"
};
const FOREIGN_VALUES = {
  'None': 'write null', 'nil': 'write null', 'undefined': 'write null', 'NULL': 'write null', 'Null': 'write null',
  'True': 'write true', 'TRUE': 'write true', 'False': 'write false', 'FALSE': 'write false'
};
// Operators the Java parser still accepts, deprecated, that the catalog does not list
const DEPRECATED_OPERATORS = ['~~', '!~~', 'not contains', 'not regex', 'not range', 'not is', 'starts with', 'ends with'];
const VALUE_FORMS = "a quoted literal 'x', a number, true, false, null, or a function ${...}";

function operatorIgnoringCase(word) {
  const normalized = word.replace(/_/g, '').toLowerCase();
  for (const op of Object.keys(OPERATORS).concat(DEPRECATED_OPERATORS)) {
    if (/^!?[a-zA-Z]+$/.test(op) && op.toLowerCase() === normalized) return op;
  }
  return null;
}

// What to write for a word where an operator is expected, or null
function operatorHint(word, nextWord) {
  const lower = word.toLowerCase();
  if (['=', '===', '=<', '=>'].includes(lower)) return `Unknown operator ${word}: did you mean ==?`;
  if (['<>', '=!=', '!==', '~='].includes(lower)) return `Unknown operator ${word}: did you mean !=?`;
  if (lower === 'and' || lower === '&') {
    return `Unknown operator ${word}: use && or and (in lower case) for and, and || or or for or`;
  }
  if (lower === 'or' || lower === '|') {
    return `Unknown operator ${word}: use || or or (in lower case) for or, and && or and for and`;
  }
  if ((lower === 'not' || lower === '!') && nextWord) {
    const negated = FOREIGN_NEGATED[nextWord.toLowerCase()];
    if (negated) return `Unknown operator ${word} ${nextWord}: ${negated}`;
    const op = operatorIgnoringCase(nextWord);
    if (op && /^[a-zA-Z]/.test(op)) {
      return `Unknown operator ${word} ${nextWord}: a comparison is negated with ! in front of its operator: write !${op}`;
    }
  }
  const foreign = FOREIGN_OPERATORS[lower.replace(/_/g, '')];
  if (foreign) return `Unknown operator ${word}: ${foreign}`;
  const op = operatorIgnoringCase(word);
  if (op && op !== word) return `Unknown operator ${word}: operators are case sensitive: write ${op}`;
  return null;
}

// The end (exclusive) of the value that starts at i: a quoted text, a function, a number or a word
function valueEnd(text, i) {
  const ch = text[i];
  if (ch === "'" || ch === '"') {
    let j = i + 1;
    while (j < text.length && text[j] !== ch) {
      if (text[j] === '\\') j++;
      j++;
    }
    return Math.min(j + 1, text.length);
  }
  if (text.startsWith('${', i) || text.startsWith('$simple{', i)) {
    let depth = 0;
    for (let j = i; j < text.length; j++) {
      if (text[j] === '$' && text[j + 1] === '{') { depth++; j++; continue; }
      if (text.startsWith('$simple{', j)) { depth++; j += 7; continue; }
      if (text[j] === "'" || text[j] === '"') { j = valueEnd(text, j) - 1; continue; }
      if (text[j] === '}' && --depth === 0) return j + 1;
    }
    return text.length;
  }
  let j = i;
  while (j < text.length && !/[\s(),\[\]]/.test(text[j])) j++;
  return Math.max(j, i + 1);
}

function isValue(word) {
  return /^-?\d+(\.\d+)?$/.test(word) || /^[^\s'"$]\d+(\.\d+)?$/.test(word) || word === 'true' || word === 'false' || word === 'null'
    || /^['"]/.test(word) || /^\$(simple)?\{/.test(word);
}

// Checks a list after in or !in: ('DK', 'SE') or ['DK', 'SE']; returns the end of the list
function checkList(text, start, base, diagnostics) {
  const open = text[start];
  const close = open === '[' ? ']' : ')';
  const parts = [];
  let i = start + 1;
  let unquoted = false;
  let other = false;
  while (i < text.length && text[i] !== ')' && text[i] !== ']') {
    if (/[\s,]/.test(text[i])) { i++; continue; }
    const end = valueEnd(text, i);
    const word = text.substring(i, end);
    if (isValue(word)) {
      parts.push(word);
    } else if (/^[^'"${}()\[\]]+$/.test(word)) {
      parts.push(`'${word}'`);
      unquoted = true;
    } else {
      other = true;
    }
    i = end;
  }
  if (i >= text.length || text[i] !== close) {
    diagnostics.push({ severity: 'error', message: `${open} has no ending ${close} to close the list`,
      start: base + start, end: base + start + 1 });
    return text.length;
  }
  if (unquoted) {
    diagnostics.push({ severity: 'error',
      message: `Text values in a list must be quoted, as in Python, SQL and Groovy: write ${open}${parts.join(', ')}${close}`,
      start: base + start, end: base + i + 1 });
  } else if (other) {
    diagnostics.push({ severity: 'error',
      message: `A list in ${open} ${close} holds values separated by commas, such as ('DK', 'SE'), ['DK', 'SE'], (1, 2) or (\${header.a}, 'b')`,
      start: base + start, end: base + i + 1 });
  }
  return i + 1;
}

// Each operand is one value, with the ( ) of groups around it and ! or not in front of it
function checkOperands(input, segments, diagnostics) {
  // ternary, chains, init blocks and the like have their own grammar: leave them to the Java parser
  if (/\s(\?|:|~>|\?~>|\?:)\s|\$init\{|:=/.test(input)) return;
  let groups = [];
  for (let s = 0; s < segments.length; s++) {
    const seg = segments[s];
    if (seg.type !== 'operand') continue;
    const prev = s > 0 ? segments[s - 1] : null;
    const listOperator = prev && prev.type === 'operator' && ['in', '!in', 'not in'].includes(prev.value);
    const text = seg.value;
    let i = 0;
    let negated = false;
    // the ( of groups, and ! or not in front
    for (;;) {
      if (text[i] === '(' && !(listOperator && i === 0)) {
        groups.push({ ch: '(', at: seg.start + i }); i++;
      } else if (text[i] === '!' && (text[i + 1] === '(' || text[i + 1] === '$')) {
        negated = text[i + 1] === '$';
        i++;
      } else if (text.startsWith('not ', i)) {
        i += 4;
      } else if (text[i] === '[' && !listOperator) {
        diagnostics.push({ severity: 'error',
          message: "[ ] holds the list of in or !in, such as ${header.country} in ['DK', 'SE']: group a predicate with ( )",
          start: seg.start + i, end: seg.start + i + 1 });
        return;
      } else if (/\s/.test(text[i] || '')) {
        i++;
      } else {
        break;
      }
    }
    let end;
    if (listOperator && (text[i] === '(' || text[i] === '[')) {
      end = checkList(text, i, seg.start, diagnostics);
    } else {
      end = valueEnd(text, i);
      const word = text.substring(i, end);
      const rangeOperator = prev && prev.type === 'operator' && /^(!|not )?range$/.test(prev.value);
      if (rangeOperator && !/^['"$]/.test(word)) {
        diagnostics.push({ severity: 'error',
          message: `Binary operator ${prev.value} does not accept ${word} on the right hand side: write a quoted range, e.g. '${word.replace(/\.+/, '..')}'`,
          start: seg.start + i, end: seg.start + end });
        return;
      }
      if (!isValue(word)) {
        const shown = text.substring(i).split(/\s+/)[0];
        const after = text.substring(end).trim().split(/\s+/)[0] || '';
        const hint = operatorHint(word, after);
        let message;
        if (hint) {
          message = hint;
        } else if (FOREIGN_VALUES[word] && prev && prev.type === 'operator') {
          message = `Binary operator ${prev.value} does not accept ${word} on the right hand side: ${FOREIGN_VALUES[word]}`;
        } else if (word === 'not' && prev && prev.value === 'is') {
          message = "Binary operator is does not accept not on the right hand side: write !is null, as Python writes is not None and SQL is not null";
        } else if (/^\/.+\/$/.test(word)) {
          message = `Binary operator ${prev ? prev.value : ''} does not accept ${word} on the right hand side: a regular expression is quoted: write '${word.substring(1, word.length - 1)}'`;
        } else if (word.startsWith('{') && listOperator) {
          message = `Binary operator ${prev.value} does not accept ${shown} on the right hand side: a list is written in ( ) or [ ]: write ('DK', 'SE') or ['DK', 'SE']`;
        } else if (prev && prev.type === 'operator' && prev.kind === 'binary') {
          message = `Binary operator ${prev.value} does not accept ${shown} on the right hand side: write it as ${VALUE_FORMS}, e.g. '${shown}'`;
        } else {
          message = `Unexpected token ${word}: text outside \${...} must be ${VALUE_FORMS}, or an operator`;
        }
        diagnostics.push({ severity: 'error', message, start: seg.start + i, end: seg.start + end });
        return;
      }
    }
    // !${...} negates a function, so it cannot be compared: ${...} != 'x' or ${...} !in (...) is meant
    const next = s + 1 < segments.length ? segments[s + 1] : null;
    if (negated && next && next.type === 'operator' && next.kind === 'binary') {
      const op = next.value.startsWith('!') || next.value.startsWith('not ') ? next.value : '!' + next.value;
      diagnostics.push({ severity: 'error',
        message: `! cannot be compared: it negates a function, not a comparison: write \${...} ${op === '!==' ? '!=' : op} value`,
        start: seg.start, end: seg.start + 1 });
      return;
    }
    // a function may be followed by ++ or --
    let rest = text.substring(end);
    if (/^(\+\+|--)/.test(rest)) rest = rest.substring(2);
    // then the ) of groups
    let j = 0;
    while (j < rest.length && (rest[j] === ')' || /\s/.test(rest[j]))) {
      if (rest[j] === ')') {
        if (groups.length === 0) {
          diagnostics.push({ severity: 'error', message: ') has no ( to close', start: seg.start + end + j, end: seg.start + end + j + 1 });
          return;
        }
        groups.pop();
      }
      j++;
    }
    if (j < rest.length) {
      const word = rest.substring(j).split(/\s+/)[0];
      const next = rest.substring(j + word.length).trim().split(/\s+/)[0] || '';
      const message = operatorHint(word, next)
        || (rest[j] === ']' ? "[ ] holds the list of in or !in, such as ${header.country} in ['DK', 'SE']: group a predicate with ( )"
        : `Unexpected token ${word}: text outside \${...} must be ${VALUE_FORMS}, or an operator`);
      diagnostics.push({ severity: 'error', message, start: seg.start + end + j, end: seg.start + end + j + word.length });
      return;
    }
  }
  if (groups.length > 0) {
    diagnostics.push({ severity: 'error', message: '( has no ending ) to close it', start: groups[0].at, end: groups[0].at + 1 });
  }
}

function isNegation(seg) {
  return seg.type === 'operator' && (seg.value === 'not' || seg.value === '!');
}

// ========================================================================
// Autocomplete
// ========================================================================

function complete(input, cursor) {
  const suggestions = [];

  // Find context at cursor position
  const before = input.substring(0, cursor);
  const lastDollarBrace = before.lastIndexOf('${');
  const lastCloseBrace = before.lastIndexOf('}');

  if (lastDollarBrace > lastCloseBrace) {
    // We are inside a ${...} — suggest function names
    const partial = before.substring(lastDollarBrace + 2);
    const basePart = extractBaseName(partial).toLowerCase();

    for (const [name, fns] of Object.entries(FUNCTIONS)) {
      if (name.toLowerCase().startsWith(basePart)) {
        for (const fn of fns) {
          suggestions.push({
            label: fn.name,
            displayName: fn.displayName,
            description: fn.description,
            group: fn.group,
            insertText: fn.name
          });
        }
      }
    }
  } else if (before.trimEnd().endsWith('}') || /\S$/.test(before)) {
    // After a function or operand — suggest operators
    for (const [sym, op] of Object.entries(OPERATORS)) {
      if (op.kind === 'binary' || op.kind === 'logical') {
        suggestions.push({
          label: sym,
          displayName: op.displayName,
          description: op.description,
          insertText: ' ' + sym + ' '
        });
      }
    }
  }

  return suggestions;
}

// ========================================================================
// Public API
// ========================================================================

function getFunctions() {
  return FUNCTIONS;
}

function getOperators() {
  return OPERATORS;
}

// ========================================================================
// Exports (works in both Node.js and browser)
// ========================================================================

const CamelSimpleValidator = { validate, complete, getFunctions, getOperators, tokenize };

if (typeof module !== 'undefined' && module.exports) {
  module.exports = CamelSimpleValidator;
}
if (typeof globalThis !== 'undefined') {
  globalThis.CamelSimpleValidator = CamelSimpleValidator;
}

// ========================================================================
// Self-test (run with: node camel-simple-validator.js)
// ========================================================================

if (typeof require !== 'undefined' && require.main === module) {
  let passed = 0;
  let failed = 0;

  function test(name, input, mode, expectValid, expectErrorSubstring) {
    const result = validate(input, mode);
    let ok = result.valid === expectValid;
    if (expectErrorSubstring) {
      const hasMatch = result.diagnostics.some(d => d.message.includes(expectErrorSubstring));
      ok = ok && hasMatch;
    }
    if (ok) {
      passed++;
    } else {
      failed++;
      console.log(`FAIL: ${name}`);
      console.log(`  input: ${JSON.stringify(input)}`);
      console.log(`  expected valid=${expectValid}` + (expectErrorSubstring ? `, error containing "${expectErrorSubstring}"` : ''));
      console.log(`  got valid=${result.valid}, diagnostics:`, JSON.stringify(result.diagnostics, null, 2));
    }
  }

  // === Valid expressions ===
  test('simple body', '${body}', 'expression', true);
  test('header access', '${header.foo}', 'expression', true);
  test('template text', 'Hello ${body}', 'expression', true);
  test('multiple functions', '${header.from} to ${header.to}', 'expression', true);
  test('nested function in text', "Hello ${header.name}, you have ${header.count} items", 'expression', true);
  test('exchangeId', '${exchangeId}', 'expression', true);
  test('function with parens', '${trim()}', 'expression', true);
  test('function with args', '${substring(1,3)}', 'expression', true);
  test('plain text', 'Hello World', 'expression', true);
  test('empty string', '', 'expression', true);
  test('env variable', '${env.HOME}', 'expression', true);
  test('sys property', '${sys.user.name}', 'expression', true);
  test('properties', '${properties:myKey}', 'expression', true);
  test('date function', '${date(now)}', 'expression', true);
  test('camelId', '${camelId}', 'expression', true);
  test('routeId', '${routeId}', 'expression', true);
  test('exchangeProperty', '${exchangeProperty.myProp}', 'expression', true);
  test('variable', '${variable.myVar}', 'expression', true);
  test('bodyAs', '${bodyAs(String)}', 'expression', true);
  test('uppercase', '${uppercase(${body})}', 'expression', true);
  test('escape newline', 'Hello\\nWorld', 'expression', true);
  test('escape tab', 'col1\\tcol2', 'expression', true);
  test('$simple prefix', '$simple{body}', 'expression', true);

  // === Valid predicates ===
  test('simple equality', "${body} == 'foo'", 'predicate', true);
  test('numeric comparison', '${header.count} > 5', 'predicate', true);
  test('contains', "${header.title} contains 'Camel'", 'predicate', true);
  test('logical AND', "${body} == 'foo' && ${header.bar} == 'baz'", 'predicate', true);
  test('logical OR', "${body} == 'foo' || ${body} == 'bar'", 'predicate', true);
  test('not equal', "${header.type} != 'test'", 'predicate', true);
  test('regex operator', "${header.code} regex '\\d{3}'", 'predicate', true);
  test('in operator', "${header.color} in 'red,blue,green'", 'predicate', true);
  test('range operator', "${header.age} range '18..65'", 'predicate', true);
  test('is operator', "${body} is 'String'", 'predicate', true);
  test('startsWith', "${header.name} startsWith 'Camel'", 'predicate', true);
  test('endsWith', "${header.file} endsWith '.xml'", 'predicate', true);
  test('case-insensitive contains', "${header.title} containsIgnoreCase 'camel'", 'predicate', true);
  test('regex find', "${header.country} =~ 'DK|SE'", 'predicate', true);
  test('in list', "${header.country} in ('DK', 'SE')", 'predicate', true);
  test('not in list', "${header.country} not in ('DK', 'SE')", 'predicate', true);
  test('in list in brackets', "${header.country} in ['DK', 'SE']", 'predicate', true);
  test('a $ that starts no function', "${header.code} regex '^a..$'", 'predicate', true);
  test('in.header', "${in.header.foo} == 'x'", 'predicate', true);
  test('index in a function', "${body[country]} in ('DK', 'SE')", 'predicate', true);
  test('predicate in a function', "${body != null && body.size() > 0}", 'predicate', true);
  test('a } is text', '{"data": "${body}"}', 'expression', true);
  test('init block', "$init{ $a := 'x'; }init$ ${body}", 'expression', true);

  // === Refused, as the Java parser refuses them (CAMEL-28480) ===
  test('unquoted text in a list', "${header.c} in (DK, SE)", 'predicate', false, "write ('DK', 'SE')");
  test('unquoted text', "${header.c} != DK", 'predicate', false, "e.g. 'DK'");
  test('negated function compared', "!${header.c} in ('DK')", 'predicate', false, "! cannot be compared");
  test('not matches', "${header.c} not matches 'DK'", 'predicate', false, "!regex");
  test('( not closed', "(${header.a} == 'x'", 'predicate', false, "( has no ending )");
  test(') not opened', "${header.a} == 'x')", 'predicate', false, ") has no ( to close");
  test('list not closed', "${header.c} in ('DK', 'SE']", 'predicate', false, "( has no ending ) to close the list");
  test('brackets as a group', "[${header.c} == 'SE']", 'predicate', false, "[ ] holds the list");
  test('Perl eq', "${header.c} eq 'DK'", 'predicate', false, "write ==");
  test('is not null', "${header.c} is not null", 'predicate', false, "write !is null");
  test('is null', "${header.country} is null", 'predicate', true);
  test('and, or', "${header.a} == 'x' and ${header.b} == 'y' or ${header.c} == 'z'", 'predicate', true);
  test('parentheses', "(${header.a} == 'x' || ${header.b} == 'y') && ${header.c} == 'z'", 'predicate', true);
  test('not', "not (${header.a} == 'x')", 'predicate', true);
  test('and not', "${header.a} == 'x' and not ${header.b}", 'predicate', true);
  test('&& not', "${header.a} == 'x' && not ${header.b}", 'predicate', true);
  test('or not group', "${header.a} == 'x' or not (${header.b} == 'y')", 'predicate', true);
  test('deprecated not contains', "${header.foo} not contains 'ab'", 'predicate', true);
  test('deprecated not regex', "${header.foo} not regex 'a.*'", 'predicate', true);
  test('deprecated not range', "${header.foo} not range '1..5'", 'predicate', true);
  test('deprecated not is', "${header.foo} not is 'String'", 'predicate', true);
  test('regex no match', "${header.foo} !~ 'a.*'", 'predicate', true);
  test('regex whole value', "${header.foo} ==~ 'a.*'", 'predicate', true);
  test('equalsIgnoreCase', "${header.foo} equalsIgnoreCase 'ABC'", 'predicate', true);
  test('greater or equal', '${header.count} >= 10', 'predicate', true);
  test('less or equal', '${header.count} <= 100', 'predicate', true);
  test('negated function inside braces', '${!body.isEmpty()}', 'predicate', true);
  test('group', "(${header.a} == 'x' || ${header.b} == 'x') && ${header.c} == 'x'", 'predicate', true);
  test('group over lines', "(${header.a} == 'x' || ${header.b} == 'x')\n  && ${header.c} == 'x'", 'predicate', true);
  test('group inside braces', "${(header.a == 'x' || header.b == 'x') && header.c == 'x'}", 'predicate', true);
  test('negated group inside braces', "${!(header.a == 'x' || header.b == 'x')}", 'predicate', true);
  test('group in ternary', "${(header.a == 'x' || header.b == 'x') && header.c == 'x' ? 'yes' : 'no'}", 'expression', true);
  test('unknown function in group', "${(headr.a == 'x' || header.b == 'x')}", 'predicate', false, "did you mean 'header'");

  // === Invalid expressions ===
  test('unclosed function', '${body', 'expression', false, "no closing '}'");
  test('extra closing brace', 'body}', 'expression', true, "Unexpected '}'");
  test('arithmetic in a function', '${header.total + 1}', 'expression', false, "${sum(${header.total},1)} adds");
  test('arithmetic after a function', '${sum(1,2)-1}', 'expression', false, "simple has no arithmetic operators");
  test('a minus in a name', '${header.item-1}', 'expression', true);
  test('a name in brackets', '${header[x + 1]}', 'expression', true);
  test('unknown function', '${boddy}', 'expression', false, "Unknown function 'boddy'");
  test('unknown function with suggestion', '${headr.foo}', 'expression', false, "did you mean 'header'");
  test('empty function', '${}', 'expression', false, "Empty function");
  test('empty group function', '${(}', 'expression', false, "Empty function");
  test('unclosed single quote', "Hello '${body}", 'expression', false, "Single quote has no closing");
  test('unclosed double quote', 'Hello "${body}', 'expression', false, "Double quote has no closing");
  test('unknown function trim typo', '${trm()}', 'expression', false, "did you mean 'trim'");

  // === Invalid predicates ===
  test('operator no RHS', "${body} ==", 'predicate', false, "no right-hand side");
  test('operator no LHS', "== 'foo'", 'predicate', false, "no left-hand side");
  test('and no RHS', "${body} == 'foo' and", 'predicate', false, "no right-hand side");
  test('not no RHS', "${body} == 'foo' and not", 'predicate', false, "no right-hand side");
  test('not contains no RHS', "${header.foo} not contains", 'predicate', false, "no right-hand side");

  // === Predicate warnings ===
  test('misspelled operator', "${header.foo} contans 'bar'", 'predicate', false, "did you mean 'contains'");

  // === Summary ===
  console.log(`\n${passed + failed} tests: ${passed} passed, ${failed} failed`);
  if (failed > 0) {
    process.exit(1);
  }
}
