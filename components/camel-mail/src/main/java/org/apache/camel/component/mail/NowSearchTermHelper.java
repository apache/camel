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

import java.time.Instant;
import java.time.LocalDate;
import java.time.ZoneId;
import java.time.ZoneOffset;
import java.util.ArrayList;
import java.util.Date;
import java.util.List;

import jakarta.mail.search.AndTerm;
import jakarta.mail.search.ComparisonTerm;
import jakarta.mail.search.NotTerm;
import jakarta.mail.search.OrTerm;
import jakarta.mail.search.ReceivedDateTerm;
import jakarta.mail.search.SearchTerm;
import jakarta.mail.search.SentDateTerm;

/**
 * Splits a search term that has a {@link NowSearchTerm}, which an IMAP server cannot search for, into a term for the
 * server, that finds all the matching mails and some more, and a term that selects the matching ones of those mails.
 */
final class NowSearchTermHelper {

    private NowSearchTermHelper() {
    }

    /**
     * The part of the term that must be matched on the mails the server found with {@link #toServerTerm(SearchTerm)}.
     * The other parts are left to the server, as matching them can read the mail (such as its body).
     *
     * @return the term, or <tt>null</tt> if the server can search for the given term as it is
     */
    static SearchTerm toClientTerm(SearchTerm term) {
        if (term instanceof AndTerm and) {
            List<SearchTerm> terms = new ArrayList<>();
            for (SearchTerm child : and.getTerms()) {
                SearchTerm clientTerm = toClientTerm(child);
                if (clientTerm != null) {
                    terms.add(clientTerm);
                }
            }
            return and(terms);
        }
        return hasNow(term) ? term : null;
    }

    /**
     * The term to search for on the server now. It matches every mail that the given term matches.
     *
     * @return the term, or <tt>null</tt> if every mail can match
     */
    static SearchTerm toServerTerm(SearchTerm term) {
        if (!hasNow(term)) {
            return term;
        }
        if (term instanceof AndTerm and) {
            List<SearchTerm> terms = new ArrayList<>();
            for (SearchTerm child : and.getTerms()) {
                SearchTerm serverTerm = toServerTerm(child);
                if (serverTerm != null) {
                    terms.add(serverTerm);
                }
            }
            return and(terms);
        }
        if (term instanceof OrTerm or) {
            List<SearchTerm> terms = new ArrayList<>();
            for (SearchTerm child : or.getTerms()) {
                SearchTerm serverTerm = toServerTerm(child);
                if (serverTerm == null) {
                    return null;
                }
                terms.add(serverTerm);
            }
            return new OrTerm(terms.toArray(new SearchTerm[0]));
        }
        if (term instanceof NowSearchTerm now) {
            return toDays(now.getComparison(), now.isSentDate(), now.getDate());
        }
        // a NotTerm: the days find more mails than the time, so without them it would find too few
        return null;
    }

    /**
     * The days to search for, to find every mail whose date compares to the given date.
     * <p/>
     * IMAP compares only the day, as it is written in the mail (sent date) or stored by the server (received date), and
     * disregards the time and the time zone. So the day of a mail can be another one than the day of the same moment
     * here. {@link ZoneOffset#MIN} and {@link ZoneOffset#MAX} are beyond all time zones in use.
     */
    static SearchTerm toDays(int comparison, boolean sentDate, Date date) {
        Instant instant = date.toInstant();
        LocalDate firstDay = instant.atOffset(ZoneOffset.MIN).toLocalDate();
        LocalDate dayAfterLast = instant.atOffset(ZoneOffset.MAX).toLocalDate().plusDays(1);
        switch (comparison) {
            case ComparisonTerm.GE:
            case ComparisonTerm.GT:
                return dayTerm(ComparisonTerm.GE, sentDate, firstDay);
            case ComparisonTerm.LE:
            case ComparisonTerm.LT:
                return dayTerm(ComparisonTerm.LT, sentDate, dayAfterLast);
            case ComparisonTerm.EQ:
                return new AndTerm(
                        dayTerm(ComparisonTerm.GE, sentDate, firstDay),
                        dayTerm(ComparisonTerm.LT, sentDate, dayAfterLast));
            default:
                // NE: a mail of any day can match
                return null;
        }
    }

    private static SearchTerm dayTerm(int comparison, boolean sentDate, LocalDate day) {
        // Jakarta Mail sends the day of the date in the default time zone
        Date date = Date.from(day.atStartOfDay(ZoneId.systemDefault()).toInstant());
        return sentDate ? new SentDateTerm(comparison, date) : new ReceivedDateTerm(comparison, date);
    }

    private static SearchTerm and(List<SearchTerm> terms) {
        if (terms.isEmpty()) {
            return null;
        }
        return terms.size() == 1 ? terms.get(0) : new AndTerm(terms.toArray(new SearchTerm[0]));
    }

    private static boolean hasNow(SearchTerm term) {
        if (term instanceof AndTerm and) {
            return hasNow(and.getTerms());
        } else if (term instanceof OrTerm or) {
            return hasNow(or.getTerms());
        } else if (term instanceof NotTerm not) {
            return hasNow(not.getTerm());
        }
        // a subclass can match other mails, so it is handled as any other custom term
        return term != null && term.getClass() == NowSearchTerm.class;
    }

    private static boolean hasNow(SearchTerm[] terms) {
        for (SearchTerm term : terms) {
            if (hasNow(term)) {
                return true;
            }
        }
        return false;
    }
}
