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
package org.apache.camel.component.google.sheets.stream;

import org.apache.camel.spi.Metadata;

/**
 * Constants used in Camel Google Sheets Stream
 */
public final class GoogleSheetsStreamConstants {

    private static final String PROPERTY_PREFIX = "CamelGoogleSheets";

    /**
     * The ID of the spreadsheet.
     */
    @Metadata(description = "The ID of the spreadsheet.", javaType = "String")
    public static final String SPREADSHEET_ID = PROPERTY_PREFIX + "SpreadsheetId";
    /**
     * The URL of the spreadsheet. Set only when the whole spreadsheet is polled (range not set).
     */
    @Metadata(description = "The URL of the spreadsheet. Set only when the whole spreadsheet is polled (range not set).",
              javaType = "String")
    public static final String SPREADSHEET_URL = PROPERTY_PREFIX + "SpreadsheetUrl";
    /**
     * The major dimension of the values of the range: ROWS or COLUMNS.
     */
    @Metadata(description = "The major dimension of the values of the range: ROWS or COLUMNS.", javaType = "String")
    public static final String MAJOR_DIMENSION = PROPERTY_PREFIX + "MajorDimension";
    /**
     * The range the values cover, in A1 notation.
     */
    @Metadata(description = "The range the values cover, in A1 notation.", javaType = "String")
    public static final String RANGE = PROPERTY_PREFIX + "Range";
    /**
     * The position of the range among the ranges of the poll, starting at 1.
     */
    @Metadata(description = "The position of the range among the ranges of the poll, starting at 1.", javaType = "int")
    public static final String RANGE_INDEX = PROPERTY_PREFIX + "RangeIndex";
    /**
     * The position of the row (or column, by majorDimension) in its range, starting at 1. Set only with splitResults.
     */
    @Metadata(description = "The position of the row (or column, by majorDimension) in its range, starting at 1. Set"
                            + " only with splitResults.",
              javaType = "int")
    public static final String VALUE_INDEX = PROPERTY_PREFIX + "ValueIndex";

    /**
     * Prevent instantiation.
     */
    private GoogleSheetsStreamConstants() {
    }
}
