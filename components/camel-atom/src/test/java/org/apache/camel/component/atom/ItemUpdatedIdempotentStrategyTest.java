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
package org.apache.camel.component.atom;

import com.apptasticsoftware.rssreader.DateTime;
import com.apptasticsoftware.rssreader.Item;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

public class ItemUpdatedIdempotentStrategyTest {

    /**
     * This class tests the isValidItem method in the ItemUpdatedIdempotentStrategy class. The method determines whether
     * an RSS item is valid based on its updated or published date in relation to the previously processed item.
     */

    private static Item item(String id, String updated, String published) {
        Item item = new Item(new DateTime());
        item.setGuid(id);
        item.setUpdated(updated);
        item.setPubDate(published);
        return item;
    }

    @Test
    void testValidEntryWithNewerUpdatedDate() {
        ItemUpdatedIdempotentStrategy strategy = new ItemUpdatedIdempotentStrategy();

        assertTrue(strategy.isValidItem(item("urn:entry:2", "2023-02-01T00:00:00Z", null)));
        assertFalse(strategy.isValidItem(item("urn:entry:1", "2023-01-01T00:00:00Z", null)));
    }

    @Test
    void testValidEntryWithPubDateFallback() {
        ItemUpdatedIdempotentStrategy strategy = new ItemUpdatedIdempotentStrategy();

        assertTrue(strategy.isValidItem(item("urn:entry:2", null, "2023-03-01T00:00:00Z")));
        assertFalse(strategy.isValidItem(item("urn:entry:1", null, "2023-01-01T00:00:00Z")));
    }

    @Test
    void testValidEntryWithNoDatesAvailable() {
        ItemUpdatedIdempotentStrategy strategy = new ItemUpdatedIdempotentStrategy();

        assertTrue(strategy.isValidItem(item("urn:entry:1", null, null)));
    }

    @Test
    void testEntryWithInvalidDateString() {
        ItemUpdatedIdempotentStrategy strategy = new ItemUpdatedIdempotentStrategy();

        assertTrue(strategy.isValidItem(item("urn:entry:1", "invalid-date", "invalid-date")));
        // an entry without a date that can be parsed is always routed
        assertTrue(strategy.isValidItem(item("urn:entry:1", "invalid-date", "invalid-date")));
    }

    @Test
    void testEntryWithEqualDate() {
        ItemUpdatedIdempotentStrategy strategy = new ItemUpdatedIdempotentStrategy();

        // First item is valid
        assertTrue(strategy.isValidItem(item(null, "2023-01-01T00:00:00Z", null)));
        // Second item without an id is invalid because it has the same updated date
        assertFalse(strategy.isValidItem(item(null, "2023-01-01T00:00:00Z", null)));
    }

    @Test
    void testEntriesWithEqualDateAndDifferentIds() {
        Item item1 = item("urn:entry:1", "2023-01-01T00:00:00Z", null);
        Item item2 = item("urn:entry:2", "2023-01-01T00:00:00Z", null);
        ItemUpdatedIdempotentStrategy strategy = new ItemUpdatedIdempotentStrategy();

        // two entries with the same date are both new
        assertTrue(strategy.isValidItem(item1));
        assertTrue(strategy.isValidItem(item2));

        // and both were routed already
        assertFalse(strategy.isValidItem(item1));
        assertFalse(strategy.isValidItem(item2));
    }

    @Test
    void testEntriesWithEqualDateAndNoIdAreDistinguishedByTheirLink() {
        Item item1 = item(null, "2023-01-01T00:00:00Z", null);
        item1.setLink("https://example.com/entry/1");
        Item item2 = item(null, "2023-01-01T00:00:00Z", null);
        item2.setLink("https://example.com/entry/2");
        ItemUpdatedIdempotentStrategy strategy = new ItemUpdatedIdempotentStrategy();

        // without an atom:id, two entries with the same date and different links are both new
        assertTrue(strategy.isValidItem(item1));
        assertTrue(strategy.isValidItem(item2));

        // and both were routed already
        assertFalse(strategy.isValidItem(item1));
        assertFalse(strategy.isValidItem(item2));
    }

    @Test
    void testTimeZoneOffsetIsCompared() {
        ItemUpdatedIdempotentStrategy strategy = new ItemUpdatedIdempotentStrategy();

        assertTrue(strategy.isValidItem(item("urn:entry:1", "2024-01-01T10:00:00Z", null)));
        // 09:30 at UTC-1 is 10:30 UTC, so this entry is newer
        assertTrue(strategy.isValidItem(item("urn:entry:2", "2024-01-01T09:30:00-01:00", null)));
        // 11:00 at UTC+2 is 09:00 UTC, so this entry is older
        assertFalse(strategy.isValidItem(item("urn:entry:3", "2024-01-01T11:00:00+02:00", null)));
    }

    @Test
    void testSameInstantInAnotherTimeZoneIsTheSameDate() {
        ItemUpdatedIdempotentStrategy strategy = new ItemUpdatedIdempotentStrategy();

        assertTrue(strategy.isValidItem(item("urn:entry:1", "2024-01-01T10:00:00Z", null)));
        // the same entry with the same instant written with another offset was routed already
        assertFalse(strategy.isValidItem(item("urn:entry:1", "2024-01-01T12:00:00+02:00", null)));
    }

    @Test
    void testRfc822Dates() {
        ItemUpdatedIdempotentStrategy strategy = new ItemUpdatedIdempotentStrategy();

        assertTrue(strategy.isValidItem(item("urn:entry:2", null, "Tue, 02 Jan 2024 10:00:00 GMT")));
        // an older entry with an RFC 822 date is skipped, it was routed on every poll before
        assertFalse(strategy.isValidItem(item("urn:entry:1", null, "Mon, 01 Jan 2024 10:00:00 GMT")));
        assertFalse(strategy.isValidItem(item("urn:entry:2", null, "Tue, 02 Jan 2024 10:00:00 GMT")));
    }

    @Test
    void testDateOnlyValues() {
        ItemUpdatedIdempotentStrategy strategy = new ItemUpdatedIdempotentStrategy();

        assertTrue(strategy.isValidItem(item("urn:entry:2", "2024-01-02", null)));
        assertFalse(strategy.isValidItem(item("urn:entry:1", "2024-01-01", null)));
    }
}
