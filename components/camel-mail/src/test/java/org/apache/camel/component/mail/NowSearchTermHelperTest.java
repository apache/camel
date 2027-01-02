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
package org.apache.camel.component.mail;

import java.time.Duration;
import java.time.Instant;
import java.time.LocalDate;
import java.time.ZoneId;
import java.time.ZoneOffset;
import java.util.Date;
import java.util.List;
import java.util.TimeZone;

import jakarta.mail.Message;
import jakarta.mail.search.AndTerm;
import jakarta.mail.search.ComparisonTerm;
import jakarta.mail.search.DateTerm;
import jakarta.mail.search.NotTerm;
import jakarta.mail.search.OrTerm;
import jakarta.mail.search.ReceivedDateTerm;
import jakarta.mail.search.SearchTerm;
import jakarta.mail.search.SentDateTerm;
import jakarta.mail.search.SubjectTerm;

import org.apache.camel.component.mail.SearchTermBuilder.Comparison;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.parallel.ResourceLock;
import org.junit.jupiter.api.parallel.Resources;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.EnumSource;
import org.junit.jupiter.params.provider.ValueSource;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertInstanceOf;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertSame;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

class NowSearchTermHelperTest {

    private static final Duration DAY = Duration.ofDays(1);
    private static final SearchTerm SUBJECT = new SubjectTerm("Camel");

    @ParameterizedTest
    @ValueSource(strings = { "UTC", "Europe/Istanbul", "America/New_York", "Etc/GMT+12", "Pacific/Kiritimati" })
    @ResourceLock(Resources.TIME_ZONE)
    void serverFindsEveryMailThatMatches(String zone) throws Exception {
        TimeZone defaultZone = TimeZone.getDefault();
        TimeZone.setDefault(TimeZone.getTimeZone(zone));
        try {
            // every hour of two days, with the start of daylight saving time in New York, and around midnight
            Instant start = Instant.parse("2026-03-07T12:00:00Z");
            for (int hour = 0; hour < 48; hour++) {
                for (int second = -1; second <= 1; second++) {
                    Instant now = start.plus(Duration.ofHours(hour)).plusSeconds(second);
                    for (Comparison comparison : Comparison.values()) {
                        assertServerFinds(comparison, now);
                    }
                }
            }
        } finally {
            TimeZone.setDefault(defaultZone);
        }
    }

    private static void assertServerFinds(Comparison comparison, Instant now) throws Exception {
        DateTerm exact = new SentDateTerm(comparison.asNum(), Date.from(now));
        SearchTerm days = NowSearchTermHelper.toDays(comparison.asNum(), true, Date.from(now));
        List<Duration> offsets = List.of(
                Duration.ofDays(-30), DAY.negated(), Duration.ofSeconds(-1), Duration.ZERO, Duration.ofSeconds(1), DAY,
                Duration.ofDays(30));
        for (Duration offset : offsets) {
            Instant sent = now.plus(offset);
            Message mail = mock(Message.class);
            when(mail.getSentDate()).thenReturn(Date.from(sent));
            if (exact.match(mail)) {
                for (int zone = -12; zone <= 14; zone++) {
                    // the day that is written in the mail, or that the server has for it
                    LocalDate day = sent.atOffset(ZoneOffset.ofHours(zone)).toLocalDate();
                    assertTrue(serverMatches(days, day), () -> comparison + " " + now + ": " + sent + " as " + day);
                }
                // when Jakarta Mail does not use the server for the term
                assertTrue(days == null || days.match(mail), () -> comparison + " " + now + ": " + sent);
            }
        }
    }

    /**
     * Matches only the days, as an IMAP server does (RFC 9051, SEARCH).
     */
    private static boolean serverMatches(SearchTerm term, LocalDate day) {
        if (term == null) {
            return true;
        }
        if (term instanceof AndTerm and) {
            return List.of(and.getTerms()).stream().allMatch(t -> serverMatches(t, day));
        }
        DateTerm date = assertInstanceOf(DateTerm.class, term);
        LocalDate searched = date.getDate().toInstant().atZone(ZoneId.systemDefault()).toLocalDate();
        return switch (date.getComparison()) {
            case ComparisonTerm.GE -> !day.isBefore(searched);
            case ComparisonTerm.LT -> day.isBefore(searched);
            default -> throw new IllegalArgumentException("Unexpected comparison: " + date.getComparison());
        };
    }

    @ParameterizedTest
    @EnumSource(value = Comparison.class, names = { "GE", "GT", "EQ" })
    void serverDoesNotFindMailsSentDaysBefore(Comparison comparison) {
        Instant now = Instant.parse("2026-03-07T12:00:00Z");
        SearchTerm days = NowSearchTermHelper.toDays(comparison.asNum(), true, Date.from(now));

        assertFalse(serverMatches(days, LocalDate.parse("2026-03-05")));
    }

    @ParameterizedTest
    @EnumSource(value = Comparison.class, names = { "LE", "LT", "EQ" })
    void serverDoesNotFindMailsSentDaysAfter(Comparison comparison) {
        Instant now = Instant.parse("2026-03-07T12:00:00Z");
        SearchTerm days = NowSearchTermHelper.toDays(comparison.asNum(), true, Date.from(now));

        assertFalse(serverMatches(days, LocalDate.parse("2026-03-09")));
    }

    @Test
    void sentAndReceivedDate() {
        assertInstanceOf(SentDateTerm.class, NowSearchTermHelper.toServerTerm(now(Comparison.GE, true)));
        assertInstanceOf(ReceivedDateTerm.class, NowSearchTermHelper.toServerTerm(now(Comparison.GE, false)));
    }

    @Test
    void termWithoutNowIsNotChanged() {
        SearchTerm term = new AndTerm(SUBJECT, new NotTerm(new SentDateTerm(ComparisonTerm.GE, new Date())));

        assertNull(NowSearchTermHelper.toClientTerm(term));
        assertSame(term, NowSearchTermHelper.toServerTerm(term));
        assertNull(NowSearchTermHelper.toClientTerm(null));
        assertNull(NowSearchTermHelper.toServerTerm(null));
    }

    @Test
    void andTermLeavesTheOtherTermsToTheServer() {
        SearchTerm now = now(Comparison.GE, true);
        SearchTerm term = new AndTerm(new AndTerm(SUBJECT, now), SUBJECT);

        assertSame(now, NowSearchTermHelper.toClientTerm(term));
        AndTerm server = assertInstanceOf(AndTerm.class, NowSearchTermHelper.toServerTerm(term));
        assertSame(SUBJECT, server.getTerms()[1]);
        AndTerm nested = assertInstanceOf(AndTerm.class, server.getTerms()[0]);
        assertSame(SUBJECT, nested.getTerms()[0]);
        assertInstanceOf(SentDateTerm.class, nested.getTerms()[1]);
    }

    @Test
    void orTermIsMatchedAsAWhole() {
        SearchTerm term = new OrTerm(SUBJECT, now(Comparison.GE, true));

        assertSame(term, NowSearchTermHelper.toClientTerm(term));
        OrTerm server = assertInstanceOf(OrTerm.class, NowSearchTermHelper.toServerTerm(term));
        assertSame(SUBJECT, server.getTerms()[0]);
        assertInstanceOf(SentDateTerm.class, server.getTerms()[1]);
    }

    @Test
    void notTermIsNotSearchedOnTheServer() {
        SearchTerm not = new NotTerm(new OrTerm(SUBJECT, now(Comparison.GE, true)));

        assertSame(not, NowSearchTermHelper.toClientTerm(not));
        assertNull(NowSearchTermHelper.toServerTerm(not));
        // the other terms of an AND are still searched for, but not those of an OR
        assertSame(SUBJECT, NowSearchTermHelper.toServerTerm(new AndTerm(SUBJECT, not)));
        assertNull(NowSearchTermHelper.toServerTerm(new OrTerm(SUBJECT, not)));
    }

    @Test
    void notEqualIsNotSearchedOnTheServer() {
        SearchTerm now = now(Comparison.NE, true);

        assertSame(now, NowSearchTermHelper.toClientTerm(now));
        assertNull(NowSearchTermHelper.toServerTerm(now));
    }

    @Test
    void subclassIsACustomTerm() {
        SearchTerm custom = new NowSearchTerm(ComparisonTerm.GE, true, 0) {
            @Override
            public boolean match(Message mail) {
                return true;
            }
        };

        assertNull(NowSearchTermHelper.toClientTerm(custom));
        assertSame(custom, NowSearchTermHelper.toServerTerm(custom));
    }

    @Test
    void dateIsComputedEachTime() {
        long before = System.currentTimeMillis();
        Date date = new NowSearchTerm(ComparisonTerm.GE, true, DAY.toMillis()).getDate();

        assertEquals(DAY.toMillis(), date.getTime() - before, 60_000);
    }

    private static SearchTerm now(Comparison comparison, boolean sentDate) {
        return new NowSearchTerm(comparison.asNum(), sentDate, 0);
    }
}
