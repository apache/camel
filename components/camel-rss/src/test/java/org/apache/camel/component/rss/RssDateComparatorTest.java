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
package org.apache.camel.component.rss;

import java.util.ArrayList;
import java.util.Date;
import java.util.List;

import com.rometools.rome.feed.synd.SyndEntry;
import com.rometools.rome.feed.synd.SyndEntryImpl;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

public class RssDateComparatorTest {

    private static SyndEntry entry(String title, Long published) {
        SyndEntry entry = new SyndEntryImpl();
        entry.setTitle(title);
        if (published != null) {
            entry.setPublishedDate(new Date(published));
        }
        return entry;
    }

    @Test
    public void entryWithoutDateIsOrderedConsistently() {
        RssDateComparator comparator = new RssDateComparator();
        SyndEntry noDate = entry("none", null);
        SyndEntry dated = entry("dated", 1000L);

        assertTrue(comparator.compare(noDate, dated) < 0);
        assertTrue(comparator.compare(dated, noDate) > 0);
        assertEquals(0, comparator.compare(noDate, entry("none2", null)));
    }

    @Test
    public void sortNewestFirstWithEntriesWithoutDateFirst() {
        List<SyndEntry> entries = new ArrayList<>(
                List.of(entry("old", 1000L), entry("none", null), entry("new", 3000L), entry("middle", 2000L)));

        entries.sort(new RssDateComparator());

        // the entries are routed from the end of the list: the oldest first, the entries without a date last
        assertEquals(List.of("none", "new", "middle", "old"), entries.stream().map(SyndEntry::getTitle).toList());
    }
}
