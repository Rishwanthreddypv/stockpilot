package com.growfin.stockpilot.movement;

import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;

import static org.assertj.core.api.Assertions.assertThat;

class MovementCsvTests {
    @ParameterizedTest
    @ValueSource(strings = {"=1+1", "+2", "-4", "@SUM(1)", " \t=1", "\uFEFF=1", "\uFF1D1", "\ttext", "\rtext", "\ntext"})
    void makesFormulaLikeTextInertWithoutRemovingAnyOriginalCharacters(String value) {
        assertThat(MovementCsv.cell(value)).isEqualTo("\"'" + value + "\"");
    }

    @ParameterizedTest
    @ValueSource(strings = {"SKU-1", "crate #1", "blue, 2", "first\nsecond", "one+two"})
    void preservesOrdinaryTextAsOneQuotedField(String value) {
        assertThat(MovementCsv.cell(value)).isEqualTo("\"" + value + "\"");
    }
}
