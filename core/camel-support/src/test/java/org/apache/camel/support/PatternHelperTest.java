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
package org.apache.camel.support;

import java.util.Arrays;
import java.util.Locale;
import java.util.regex.Pattern;
import java.util.regex.PatternSyntaxException;

import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

class PatternHelperTest {

    @Test
    void testSimplePatternExactMatch() {
        assertTrue(PatternHelper.matchSimplePattern("crm", "crm"));
        assertTrue(PatternHelper.matchSimplePattern("crm", "CRM"));
        assertTrue(PatternHelper.matchSimplePattern("CRM", "crm"));
    }

    @Test
    void testSimplePatternNoMatch() {
        assertFalse(PatternHelper.matchSimplePattern("crm", "erp"));
    }

    @Test
    void testSimplePatternWildcardAll() {
        assertTrue(PatternHelper.matchSimplePattern("crm", "*"));
        assertTrue(PatternHelper.matchSimplePattern("anything", "*"));
    }

    @Test
    void testSimplePatternWildcardPrefix() {
        assertTrue(PatternHelper.matchSimplePattern("crm-tools", "crm*"));
        assertTrue(PatternHelper.matchSimplePattern("CRM-Tools", "crm*"));
        assertFalse(PatternHelper.matchSimplePattern("erp-tools", "crm*"));
        assertTrue(PatternHelper.matchSimplePattern("CrM", "cRm*"));
        assertFalse(PatternHelper.matchSimplePattern("Cr", "cRm*"));
        assertFalse(PatternHelper.matchSimplePattern("foo{bar", "foo[*"));
    }

    @Test
    void testWildcardUsesEnglishLowercaseForUnicode() {
        // Dotted I expands to two characters, so even a longer prefix can match.
        assertTrue(PatternHelper.matchSimplePattern("A\u0130", "ai\u0307*"));
        assertTrue(PatternHelper.matchPattern("ai\u0307d", "A\u0130*"));
        // Dotless i and final sigma distinguish lowercasing from equalsIgnoreCase.
        assertFalse(PatternHelper.matchSimplePattern("a\u0131d", "AI*"));
        assertFalse(PatternHelper.matchSimplePattern("aΣΣ", "aΣ*"));
    }

    @Test
    void testSimplePatternNoRegexFallback() {
        // "a.b" as regex would match "axb" — simple pattern must NOT do this
        assertFalse(PatternHelper.matchSimplePattern("axb", "a.b"));
        // contrast with the full matchPattern which does fall back to regex
        assertTrue(PatternHelper.matchPattern("axb", "a.b"));
    }

    @Test
    void testSimplePatternNullSafety() {
        assertFalse(PatternHelper.matchSimplePattern(null, "crm"));
        assertFalse(PatternHelper.matchSimplePattern("crm", null));
        assertFalse(PatternHelper.matchSimplePattern(null, null));
    }

    @Test
    void testSimplePatternsMultiple() {
        String[] patterns = { "crm", "erp*" };
        assertTrue(PatternHelper.matchSimplePatterns("crm", patterns));
        assertTrue(PatternHelper.matchSimplePatterns("erp-tools", patterns));
        assertFalse(PatternHelper.matchSimplePatterns("billing", patterns));
    }

    @Test
    void testPatternTrailingStarAlsoMeansZeroOfThePreviousCharacter() {
        // removeHeaders("Camel*") must keep removing a header named Came, as * is also a regex quantifier
        assertTrue(PatternHelper.matchPattern("Came", "Camel*"));
        assertTrue(PatternHelper.matchPattern("came", "Camel*"));
        assertTrue(PatternHelper.matchPattern("", "a*"));
        assertFalse(PatternHelper.matchPattern("Cam", "Camel*"));
        assertFalse(PatternHelper.matchPattern("Camx", "Camel*"));
    }

    @Test
    void testPatternTrailingStarAppliesToTheWholeCodePoint() {
        // the previous character can be a surrogate pair, which is two chars in the name length
        assertTrue(PatternHelper.matchPattern("a", "a\uD83D\uDE00*"));
        assertFalse(PatternHelper.matchPattern("a\uD83D", "a\uD83D\uDE00*"));
    }

    @Test
    void testPatternRegexCaseFoldingIsAsciiOnly() {
        // equalsIgnoreCase folds these, the regex does not: the zero repeat form must not match
        assertFalse(PatternHelper.matchPattern("\u00E4", "\u00C4b*"));
    }

    @Test
    void testPatternRepeatedFinalSigmaMatchesAsRegex() {
        // toLowerCase turns the last sigma into a final sigma, so the wildcard prefix match fails and the regex decides
        assertTrue(PatternHelper.matchPattern("aΣΣ", "aΣ*"));
    }

    @Test
    void testPatternKeepsMatchingAsRegex() {
        assertTrue(PatternHelper.matchPattern("b", "a|b"));
        assertTrue(PatternHelper.matchPattern("b", "[ab]"));
        assertTrue(PatternHelper.matchPattern("aa", "a{2}"));
        assertTrue(PatternHelper.matchPattern("a", "^a$"));
        assertTrue(PatternHelper.matchPattern("a", "(a)"));
        assertTrue(PatternHelper.matchPattern("aa", "a+"));
        assertTrue(PatternHelper.matchPattern("", "a?"));
        assertTrue(PatternHelper.matchPattern("5", "\\d"));
        assertTrue(PatternHelper.matchPattern("abc", "a.c"));
        assertTrue(PatternHelper.matchPattern("xbb", "x.b*"));
    }

    @Test
    void testPatternInvalidRegexDoesNotMatch() {
        assertFalse(PatternHelper.matchPattern("a", "["));
        assertFalse(PatternHelper.matchPattern("a", "(a"));
    }

    @Test
    void testPatternGivesTheSameResultAsAlwaysTryingTheRegex() {
        String[] names = {
                "", "a", "A", "b", "ab", "aB", "abb", "abc", "Came", "came", "Camel", "CAMEL", "Camell",
                "CamelFoo", "Cam", "Camx", "a.b", "a*", "*", "\u00E4", "\u00C4", "a\uD83D\uDE00", "\uD83D\uDE00", "a b",
                "a\u03A3\u03A3" };
        String[] patterns = {
                "", "a", "ab", "abc", "a*", "ab*", "abc*", "Camel", "Camel*", "camel*", "Camel.*", "*",
                "**", "a**", "*a", "a.b", "a.b*", "a|b", "[ab]", "[ab]*", "(a)*", "a+", "a+*", "a?", "a?*", "\\*",
                "a\\*", "a{2}", "a}", "a]", "[", "(a", "\u00C4", "\u00C4b*", "\u00E4*", "a\uD83D\uDE00*",
                "\uD83D\uDE00*", "a b", "a b*", "a\u03A3*" };
        for (String name : names) {
            for (String pattern : patterns) {
                assertEquals(alwaysTryingTheRegex(name, pattern), PatternHelper.matchPattern(name, pattern),
                        () -> "name=" + name + " pattern=" + pattern);
            }
        }
    }

    @Test
    void testCombinePatterns() {
        assertNull(PatternHelper.combinePatterns());
        assertNull(PatternHelper.combinePatterns((String[]) null));
        assertNull(PatternHelper.combinePatterns(null, null));
        assertEquals("Camel*", PatternHelper.combinePatterns("Camel*"));
        assertEquals("Camel*", PatternHelper.combinePatterns(null, "Camel*"));
        assertEquals("header1|header3", PatternHelper.combinePatterns("header1", "header3"));
        assertEquals("header1|Camel.*|(?:Camel*)|(?:Beer(Heineken|Tuborg))|\\Q*File\\E.*|\\Qa(\\E",
                PatternHelper.combinePatterns("header1", "Camel*", "Beer(Heineken|Tuborg)", "*File*", "a("));
        // a wildcard with regular expression characters keeps its wildcard match too, unless it ends with .*
        assertEquals("\\Qmy.app\\E.*|(?:my.app*)|\\QBeer(X)\\E.*|(?:Beer(X)*)|(?:kafka.*)|\\Q{{keep}}\\E",
                PatternHelper.combinePatterns("my.app*", "Beer(X)*", "kafka.*", "{{keep}}"));
    }

    @Test
    void testCombinePatternsMatchesAsAnyOfThePatterns() {
        String[] patterns = {
                "header1", "Camel*", "Beer(Heineken|Tuborg)", ".*Id", "my.app*", "Beer(X)*", "kafka.*", "*File*", "a(",
                "x-y", "*" };
        String[] names = {
                "header1", "HEADER1", "header2", "Camel", "Came", "CamelFileName", "camelfoo", "BeerHeineken",
                "beertuborg", "BeerCarlsberg", "breadcrumbId", "my.app", "my.app.id", "MY.APP.ID", "myXapp", "my.ap",
                "Beer(X)foo", "BeerX", "BeerXX", "kafka.TOPIC", "kafkaTopic", "*FileName", "FileName", "a(", "A(", "a",
                "x-y", "xy" };
        for (int i = 0; i < patterns.length; i++) {
            for (int j = i + 1; j <= patterns.length; j++) {
                String[] some = Arrays.copyOfRange(patterns, i, j);
                String combined = PatternHelper.combinePatterns(some);
                for (String name : names) {
                    assertEquals(PatternHelper.matchPatterns(name, some), PatternHelper.matchPattern(name, combined),
                            () -> "name=" + name + " patterns=" + Arrays.toString(some) + " combined=" + combined);
                }
            }
        }
    }

    // the documented match rules: exact, match all, wildcard and last the regular expression for every other name
    private static boolean alwaysTryingTheRegex(String name, String pattern) {
        if (name.equalsIgnoreCase(pattern) || "*".equals(pattern)) {
            return true;
        }
        if (pattern.endsWith("*")) {
            String text = pattern.substring(0, pattern.length() - 1);
            if (name.toLowerCase(Locale.ENGLISH).startsWith(text.toLowerCase(Locale.ENGLISH))) {
                return true;
            }
        }
        try {
            return Pattern.compile(pattern, Pattern.CASE_INSENSITIVE).matcher(name).matches();
        } catch (PatternSyntaxException e) {
            return false;
        }
    }
}
