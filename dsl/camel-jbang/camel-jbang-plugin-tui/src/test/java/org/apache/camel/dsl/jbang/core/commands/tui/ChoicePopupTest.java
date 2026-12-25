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
package org.apache.camel.dsl.jbang.core.commands.tui;

import java.util.List;

import dev.tamboui.tui.event.KeyEvent;
import org.junit.jupiter.api.Test;

import static org.assertj.core.api.Assertions.assertThat;

class ChoicePopupTest {

    private static final class NumberedPopup extends ChoicePopup<String> {

        private final boolean pickByNumber;

        NumberedPopup(boolean pickByNumber) {
            this.pickByNumber = pickByNumber;
            show(List.of("one", "two", "three"));
        }

        @Override
        protected String title() {
            return " Test ";
        }

        @Override
        protected String label(String choice) {
            return choice;
        }

        @Override
        protected String confirmLabel() {
            return "pick";
        }

        @Override
        protected boolean pickByNumber() {
            return pickByNumber;
        }
    }

    @Test
    void digitChoosesTheChoiceOfThatNumber() {
        NumberedPopup popup = new NumberedPopup(true);
        popup.handleKeyEvent(KeyEvent.ofChar('2'));
        assertThat(popup.consumePendingChoice()).isEqualTo("two");
        assertThat(popup.isVisible()).isFalse();
    }

    @Test
    void digitBeyondTheChoicesChoosesNothing() {
        NumberedPopup popup = new NumberedPopup(true);
        popup.handleKeyEvent(KeyEvent.ofChar('0'));
        popup.handleKeyEvent(KeyEvent.ofChar('4'));
        assertThat(popup.consumePendingChoice()).isNull();
        assertThat(popup.isVisible()).isTrue();
    }

    @Test
    void otherCharactersChooseNothing() {
        NumberedPopup popup = new NumberedPopup(true);
        // ARABIC-INDIC DIGIT TWO is a digit, but not one of 1 to 9
        popup.handleKeyEvent(KeyEvent.ofChar(0x0662));
        // an emoji outside the basic plane
        popup.handleKeyEvent(KeyEvent.ofChar(0x1F600));
        popup.handleKeyEvent(KeyEvent.ofChar('a'));
        assertThat(popup.consumePendingChoice()).isNull();
        assertThat(popup.isVisible()).isTrue();
    }

    @Test
    void digitsChooseNothingWithoutPickByNumber() {
        NumberedPopup popup = new NumberedPopup(false);
        popup.handleKeyEvent(KeyEvent.ofChar('2'));
        assertThat(popup.consumePendingChoice()).isNull();
        assertThat(popup.isVisible()).isTrue();
    }
}
