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

def File file = new File(basedir, "target/classes/META-INF/services/org/apache/camel/UberTypeConverterLoader")
assert file.exists()

def String data = file.text

// direct dependency
assert data.contains("org.apache.camel.component.file.GenericFileConverterLoader")
// transitive dependency
assert data.contains("org.apache.camel.converter.stream.CamelSupportBulkConverterLoader")
// system scoped dependency, returned by project.getArtifacts() since Maven 3
assert data.contains("org.apache.camel.converter.jaxp.CamelXmlJaxpBulkConverterLoader")
