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

module.exports = {
  extractConstantDisplayName: (name) => {
    return name.split('#').pop().split('@').join('.')
  },

  extractConstantName: (name) => {
    return name.split('#').pop().split('@').shift()
  },

  extractHeadersClass: (name) => {
    return name.split('#').shift()
  },

  constantLink: (artifactId, name) => {
      try {
        return `https://javadoc.io/doc/org.apache.camel/${artifactId}/latest/`
          + module.exports.extractHeadersClass(name).split('.').join('/') + '.html#'
          + module.exports.extractConstantName(name)
          + '[`' + module.exports.extractConstantDisplayName(name) + '`]'
      } catch (e) {
        console.log('error', e)
        return e.msg()
      }
  },

  // the body types of the catalog (CAMEL-24961, CAMEL-25928): one row per side of the bodyTypes section
  bodySide: (side) => {
    const sides = {
      consumerOut: 'Consumer',
      consumerReply: 'Consumer reply',
      producerIn: 'Producer input',
      producerOut: 'Producer output',
      marshalIn: 'Marshal input',
      marshalOut: 'Marshal output',
      unmarshalIn: 'Unmarshal input',
      unmarshalOut: 'Unmarshal output',
      expressionIn: 'Expression input',
      expressionOut: 'Expression result',
      transformerIn: 'Transformer input',
      transformerOut: 'Transformer output',
      eipIn: 'EIP input',
      eipOut: 'EIP output',
      eipSteps: 'Steps',
    }
    return `*${sides[side] || side}*`
  },

  // text, bytes or stream, with the Java type when the body is always of that type; or the side of another model an
  // EIP takes its body from
  bodyCarriers: (value) => {
    const from = {
      expressionIn: 'what its expression reads',
      expressionOut: 'the result of its expression',
      marshalIn: 'what its data format marshals',
      marshalOut: 'what its data format marshals to',
      unmarshalIn: 'what its data format unmarshals',
      unmarshalOut: 'what its data format unmarshals to',
      producerIn: 'what the producer of its endpoint sends',
      producerOut: 'what the producer of its endpoint leaves',
      consumerOut: 'what the consumer of its endpoint receives',
      transformerIn: 'what its data type transformer transforms',
      transformerOut: 'what its data type transformer makes',
      steps: 'what its steps end with',
    }
    if (value.from) {
      return from[value.from] || value.from
    }
    const carriers = (value.carriers || []).map((carrier) => '`' + carrier + '`')
    const words = carriers.length === 0 ? '`unknown`'
      : carriers.length === 1 ? carriers[0]
        : carriers.slice(0, -1).join(', ') + ' or ' + carriers[carriers.length - 1]
    return words + (value.javaType ? ' (`' + value.javaType + '`)' : '') + (value.format ? ', as ' + value.format : '')
  },

  // the description, the option that names the class of the body, the bodies for other values of an option, and the
  // options the body depends on
  bodyDescription: (value) => {
    // only what reads as an attribute reference ({body}, not {header.foo}, which keeps a backslash), and the cell separator
    const escape = (text) => text.replace(/\{(\w[\w-]*)\}/g, '\\{$1}').split('|').join('\\|')
    const parts = []
    if (value.description) {
      parts.push(escape(value.description) + (value.description.endsWith('.') ? '' : '.'))
    }
    if (value.javaTypeOption) {
      parts.push(`With \`${value.javaTypeOption}\` set: an object of the class it names, or null.`)
    }
    if (value.byOption && value.byOption.length) {
      // the value * is any value of the option
      parts.push(value.byOption.map((option) => (option.value === '*'
        ? `* With \`${option.option}\` set: `
        : `* With \`${option.option}=${option.value}\`: `)
        + module.exports.bodyCarriers(option)
        + (option.javaTypeOption ? `, or an object of the class \`${option.javaTypeOption}\` names when it is set` : ''))
        .join('\n'))
    }
    if (value.dependsOn && value.dependsOn.length) {
      parts.push('Not known when ' + value.dependsOn.map((option) => '`' + option + '`').join(' or ') + ' is set.')
    }
    return parts.join('\n\n')
  },

  // the fake worlds of the deterministic simulation tests (CAMEL-26438, CAMEL-26609): one row per world of the
  // dstWorlds section. The world is a test class in no JAR, so it is shown by its simple name, not linked.
  dstWorld: (name, value) => {
    const parts = ['`' + name + '`']
    if (value.fake) {
      parts.push('Fake: ' + module.exports.dstEscape(value.fake))
    }
    if (value.tests && value.tests.length) {
      parts.push('Tests: ' + value.tests.map((test) => '`' + test + '`').join(', '))
    }
    return parts.join('\n\n')
  },

  // what the world covers, the faults it injects and the invariants it checks, each as a list
  dstChecks: (value) => {
    const list = (title, items) => (items && items.length)
      ? `*${title}:*\n\n` + items.map((item) => '* ' + module.exports.dstEscape(item)).join('\n')
      : ''
    return [list('Covers', value.covers), list('Faults', value.faults), list('Invariants', value.invariants)]
      .filter((part) => part)
      .join('\n\n')
  },

  // the JIRA issues of the world, as links
  dstIssues: (value) => {
    return (value.issues || [])
      .map((issue) => `https://issues.apache.org/jira/browse/${issue}[${issue}]`)
      .join('\n\n')
  },

  // what reads as an attribute reference ({name}), and the cell separator
  dstEscape: (text) => {
    return text.replace(/\{(\w[\w-]*)\}/g, '\\{$1}').split('|').join('\\|')
  },

  // the quick facts at the top of a component page: a table made from the JSON of the component, the camel infra service
  // that runs its external system, and the pages of its Spring Boot starter and its Camel Quarkus extension
  facts: (model, infra, starterPage, quarkusPage, quarkusMode) => {
    const component = model.component
    const properties = model.properties || {}
    const componentProperties = model.componentProperties || {}
    // an option of the endpoint, or else of the component, linked to its row in the options tables
    const option = (name) => {
      const kind = !properties[name] ? 'component' : properties[name].kind === 'path' ? 'endpoint_path' : 'endpoint_query'
      return `xref:#_${kind}_option_${name}[\`${name}\`]`
    }
    const rows = []

    rows.push(['Category', module.exports.categories(component.label)])

    rows.push(['Use it as', component.consumerOnly ? 'Consumer only (`from`)'
      : component.producerOnly ? 'Producer only (`to`)' : 'Consumer (`from`) and producer (`to`)'])

    if (properties.pollStrategy && properties.delay) {
      rows.push(['Consumer', `Polls every ${module.exports.duration(properties.delay.defaultValue)} by default, set with ${option('delay')}`])
    }

    rows.push(statusRow(component), runtimesRow(starterPage, quarkusPage, quarkusMode))

    const secrets = Object.keys(properties).filter((name) => properties[name].secret)
    Object.keys(componentProperties).filter((name) => componentProperties[name].secret && !secrets.includes(name))
      .forEach((name) => secrets.push(name))
    rows.push(...secretsRow(secrets, option, '_generated_endpoint'))

    if (componentProperties.healthCheckConsumerEnabled) {
      rows.push(['Health checks', 'xref:manual::health-check.adoc[Supported]'])
    }

    if (infra) {
      rows.push(['Run it locally', `\`camel infra run ${infra}\` (xref:manual::camel-jbang-dev-services.adoc[Dev Services])`])
    }

    return factsTable(rows)
  },

  // the quick facts at the top of the page of a data format
  dataFormatFacts: (model, starterPage, quarkusPage, quarkusMode) => {
    const dataformat = model.dataformat
    const properties = model.properties || {}
    const bodies = model.bodyTypes || {}
    // the libraries of a data format with several of them, as the option library names them
    const library = {
      avro: 'ApacheAvro', avroJackson: 'Jackson', protobuf: 'GoogleProtobuf', protobufJackson: 'Jackson',
      fastjson: 'Fastjson', gson: 'Gson', jackson: 'Jackson', jsonb: 'Jsonb',
    }[dataformat.name]
    const type = dataformat.modelName === 'bindy' && ', with the `type` `Csv`, `Fixed` or `KeyValue`'
    const verbs = bodies.unmarshalOut && !bodies.marshalOut ? '`unmarshal` only' : '`marshal` and `unmarshal`'
    const secrets = Object.keys(properties).filter((name) => properties[name].secret)
    return factsTable([
      ['Category', module.exports.categories(categoryOf(dataformat))],
      ['Use it as', `\`${dataformat.modelName}\` in ${verbs}${type || (library ? `, with the \`library\` \`${library}\`` : '')}`],
      statusRow(dataformat),
      runtimesRow(starterPage, quarkusPage, quarkusMode),
      ...secretsRow(secrets, (name) => `xref:#_dataformat_option_${name}[\`${name}\`]`, '_dataformat_options'),
    ])
  },

  // the quick facts at the top of the page of a language
  languageFacts: (model, starterPage, quarkusPage, quarkusMode) => {
    const language = model.language
    const properties = model.properties || {}
    const rows = [
      ['Category', module.exports.categories(categoryOf(language))],
      // a language without an element of its own is used by name
      ['Use it as', 'Expression or predicate: ' + (language.modelName === language.name || language.modelName === 'method'
        ? `\`${language.modelName}\`` : `\`language\` with the name \`${language.name}\``)],
    ]
    if (properties.source) {
      rows.push(['Reads', 'The message body, or a header, variable or exchange property with xref:#_language_option_source[`source`]'])
    }
    rows.push(statusRow(language), language.artifactId === 'camel-core-languages'
      ? ['Runtimes', 'All: Camel Main, Spring Boot, Quarkus'] : runtimesRow(starterPage, quarkusPage, quarkusMode))
    if (Object.keys(model.languageProperties || {}).length) {
      rows.push(['Configure it', `\`camel.language.${language.name}.*\` in \`application.properties\`, see xref:#_language_configuration[the options]`])
    }
    return factsTable(rows)
  },

  // the name of a label of the catalog, such as Cloud, IoT or Big Data
  category: (label) => {
    const names = {
      ai: 'AI', api: 'API', aws: 'AWS', bigdata: 'Big Data', cms: 'CMS', csv: 'CSV', dataformat: 'Data Format', dsl: 'DSL', edi: 'EDI', eip: 'EIP', eventbus: 'Event Bus', hl7: 'HL7',
      http: 'HTTP', iot: 'IoT', javascript: 'JavaScript', jbang: 'JBang', json: 'JSON', rest: 'REST', rpc: 'RPC', saas: 'SaaS', soap: 'SOAP', webservice: 'Web Service', xml: 'XML', yaml: 'YAML',
    }
    return names[label] || label.charAt(0).toUpperCase() + label.slice(1)
  },

  // the categories of a component, such as cloud,file, as badges that link to the list of components with only those
  categories: (labels) => labels ? labels.split(',')
    .map((label) => `link:index.html?category=${label}[${module.exports.category(label)},role=component-category]`).join(' ') : '',

  // the cells of a page in a list of pages, such as the list of components: its name and artifact, its description and
  // categories, and its status, such as Stable, since 2.13
  listed: (page) => page.$xref + (page.artifactid ? ' +\n[.artifact]`' + page.artifactid + '`' : ''),

  describe: (page) => (page.description || '') + (page.category ? ' +\n' + module.exports.categories(page.category) : ''),

  status: (page) => [(page.supportlevel || '').replace('-', ', '), page.since && `since ${page.since}`].filter(Boolean).join(', '),

  // links to the tables of the page, which are far down, with how much is in each of them; to the anchors in the titles
  // of the partials, as a page can have a section of its own with the same title
  optionsLinks: (model) => jumpTo([
    ['_generated_endpoint', 'Endpoint Options', model.properties],
    ['_generated_component', 'Component Options', model.componentProperties],
    ['_generated_headers', 'Message Headers', model.headers],
    ['_generated_body', 'Message Body', model.bodyTypes, true],
  ]),

  dataFormatLinks: (model) => jumpTo([
    // the Bindy page has the annotations of the model classes instead
    ['_dataformat_options', 'Options', model.dataformat.modelName === 'bindy' ? {} : withoutId(model.properties)],
    ['_generated_body', 'Message Body', model.dataformat.modelName === 'bindy' ? {} : model.bodyTypes, true],
  ]),

  languageLinks: (model) => jumpTo([
    ['_language_options', 'Options', Object.fromEntries(
      Object.entries(withoutId(model.properties)).filter(([name, option]) => option.kind === 'attribute'))],
    ['_language_configuration', 'Language Configuration', model.languageProperties],
    ['_generated_body', 'Message Body', model.bodyTypes, true],
  ]),

  // milliseconds, or a duration such as 60000, as people read them
  duration: (value) => {
    const millis = Number(value)
    const units = [[3600000, 'hour'], [60000, 'minute'], [1000, 'second']]
    const unit = units.find(([size]) => millis >= size && millis % size === 0)
    if (!unit) {
      return `${value} milliseconds`
    }
    const count = millis / unit[0]
    return count === 1 ? unit[1] : `${count} ${unit[1]}s`
  },
}

function factsTable (rows) {
  // the macro that calls this passes its own attributes to the table, so its format has to be set again
  return ['[.component-facts,format=psv,width="100%",cols="1h,4"]', '|===']
    .concat(rows.filter(([name, value]) => value).map(([name, value]) => `|${name} |${value}`))
    .concat('|===').join('\n')
}

// the labels without the ones that every data format or every language has, as UpdateReadmeMojo has them in the header
function categoryOf (model) {
  const common = model.kind === 'dataformat' ? ['dataformat', 'transformation'] : ['language']
  return (model.label || '').split(',').filter((label) => !common.includes(label)).join(',')
}

function statusRow (model) {
  return ['Status', `${model.supportLevel}${model.deprecated ? ', deprecated' : ''}, since Camel ${
    model.firstVersion.split('.').slice(0, 2).join('.')}`]
}

function runtimesRow (starterPage, quarkusPage, quarkusMode) {
  return ['Runtimes', ['Camel Main',
    starterPage && `xref:${starterPage}[Spring Boot]`,
    quarkusPage && `xref:${quarkusPage}[Quarkus] (${quarkusMode})`].filter((runtime) => runtime).join(', ')]
}

function secretsRow (secrets, option, optionsId) {
  if (!secrets.length) {
    return []
  }
  // the ones that are set most often first, and only a few of them, so the facts stay short
  const rank = (name) => /ssl|store|proxy|signature|cert|passphrase/i.test(name) ? 2
    : /password|token|secret|key$|jaas/i.test(name) ? 0 : 1
  const sorted = [0, 1, 2].flatMap((value) => secrets.filter((name) => rank(name) === value))
  const shown = sorted.length > 5 ? sorted.slice(0, 4) : sorted
  const more = sorted.length - shown.length
  return [['Secrets', shown.map(option).join(', ')
    + (more ? ` and xref:#${optionsId}[${more} more]` : '')
    + ' +\nKeep them in xref:manual::using-propertyplaceholder.adoc[property placeholders] or a xref:manual::security.adoc#_configuration_security_using_vaults[vault]']]
}

function withoutId (properties) {
  return Object.fromEntries(Object.entries(properties || {}).filter(([name]) => name !== 'id'))
}

function jumpTo (tables) {
  const links = tables.map(([id, title, values, withoutSize]) => [id, title, Object.keys(values || {}).length, withoutSize])
    .filter(([id, title, size]) => size)
    .map(([id, title, size, withoutSize]) => `xref:#${id}[${title}]` + (withoutSize ? '' : ` (${size})`))
  return links.length ? `[.component-options-links]\nJump to: ${links.join(' | ')}` : ''
}
