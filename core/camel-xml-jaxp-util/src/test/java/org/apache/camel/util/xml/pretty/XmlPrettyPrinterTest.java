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
package org.apache.camel.util.xml.pretty;

import org.junit.jupiter.api.Assertions;
import org.junit.jupiter.api.Test;

public class XmlPrettyPrinterTest {

    @Test
    public void testPrettyPrint() throws Exception {
        String xml = "<?xml version=\"1.0\" encoding=\"UTF-8\"?><root><tag><nested>hello</nested></tag></root>";
        String expected = "<?xml version=\"1.0\" encoding=\"UTF-8\"?>\n"
                          + "<root>\n"
                          + "  <tag>\n"
                          + "    <nested>\n"
                          + "      hello\n"
                          + "    </nested>\n"
                          + "  </tag>\n"
                          + "</root>";
        String pretty = XmlPrettyPrinter.pettyPrint(xml, 2, true);
        Assertions.assertEquals(expected, pretty);
    }

    @Test
    public void testPrettyPrintNoDecl() throws Exception {
        String xml = "<?xml version=\"1.0\" encoding=\"UTF-8\"?><root><tag><nested>hello</nested></tag></root>";
        String expected = "<root>\n"
                          + "  <tag>\n"
                          + "    <nested>\n"
                          + "      hello\n"
                          + "    </nested>\n"
                          + "  </tag>\n"
                          + "</root>";
        String pretty = XmlPrettyPrinter.pettyPrint(xml, 2, false);
        Assertions.assertEquals(expected, pretty);
    }

    @Test
    public void testPrettyPrintColor() throws Exception {
        String xml = "<?xml version=\"1.0\" encoding=\"UTF-8\"?><root><tag><nested>hello</nested></tag></root>";
        String expected = "*<?xml version=\"1.0\" encoding=\"UTF-8\"?>*\n"
                          + "*<root>*\n"
                          + "  *<tag>*\n"
                          + "    *<nested>*\n"
                          + "      *hello*\n"
                          + "    *</nested>*\n"
                          + "  *</tag>*\n"
                          + "*</root>*";
        String pretty = XmlPrettyPrinter.colorPrint(xml, 2, true, new XmlPrettyPrinter.ColorPrintElement() {
            @Override
            public String color(int type, String value) {
                return "*" + value + "*";
            }
        });
        Assertions.assertEquals(expected, pretty);
    }

    @Test
    public void testPrettyPrintBeer() throws Exception {
        String xml = "<beer alc=\"4.4%\"> <kind>Fosters</kind> <name>Bell Expedition</name> </beer>";
        String expected = """
                <beer alc="4.4%">
                  <kind>
                    Fosters
                  </kind>
                  <name>
                    Bell Expedition
                  </name>
                </beer>""";
        String pretty = XmlPrettyPrinter.pettyPrint(xml, 2, false);
        Assertions.assertEquals(expected, pretty);
    }

    @Test
    public void testTextInRootAndAfterNestedElement() throws Exception {
        Assertions.assertEquals("""
                <hello>
                  world
                </hello>""", XmlPrettyPrinter.pettyPrint("<hello>world</hello>", 2));
        Assertions.assertEquals("""
                <p>
                  Hello
                  <b>
                    big
                  </b>
                  world
                </p>""", XmlPrettyPrinter.pettyPrint("<p>Hello <b>big</b> world</p>", 2));
    }

    @Test
    public void testEscapedTextAndAttributes() throws Exception {
        String expected = """
                <a>
                  <b x="1 &lt; 2 &amp; &quot;q&quot;">
                    Tom &amp; Jerry &lt; 3
                  </b>
                </a>""";
        String pretty = XmlPrettyPrinter.pettyPrint(
                "<a><b x=\"1 &lt; 2 &amp; &quot;q&quot;\">Tom &amp; Jerry &lt; 3</b></a>", 2);
        Assertions.assertEquals(expected, pretty);
        // the output is XML again, and does not change when it is printed once more
        Assertions.assertEquals(expected, XmlPrettyPrinter.pettyPrint(pretty, 2));
    }

    @Test
    public void testComments() throws Exception {
        String expected = """
                <!-- first -->
                <a>
                  <!-- note -->
                  <b>
                  </b>
                </a>
                <!-- last -->""";
        String pretty = XmlPrettyPrinter.pettyPrint("<!-- first --><a><!-- note --><b/></a><!-- last -->", 2);
        Assertions.assertEquals(expected, pretty);
        Assertions.assertEquals(expected, XmlPrettyPrinter.pettyPrint(pretty, 2));
    }

    @Test
    public void testStandalone() throws Exception {
        String pretty
                = XmlPrettyPrinter.pettyPrint("<?xml version=\"1.0\" encoding=\"UTF-8\" standalone=\"yes\"?><a/>", 2, true);
        Assertions.assertEquals("<?xml version=\"1.0\" encoding=\"UTF-8\" standalone=\"yes\"?>\n<a>\n</a>", pretty);
    }

}
