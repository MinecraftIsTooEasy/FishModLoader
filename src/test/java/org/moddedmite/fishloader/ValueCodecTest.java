package org.moddedmite.fishloader;

import com.google.gson.JsonParser;
import net.xiaoyu233.fml.config.ValueCodec;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;

class ValueCodecTest {
    @ParameterizedTest
    @CsvSource({"-1,0", "0,0", "3,3", "10,10", "11,10"})
    void clampsToInclusiveBounds(String json, int expected) {
        assertEquals(expected, ValueCodec.intRange(0, 10).decode(JsonParser.parseString(json)));
    }

    @Test
    void rejectsFractionalOrOverflowingIntegers() {
        assertThrows(ArithmeticException.class, () -> ValueCodec.INT.decode(JsonParser.parseString("1.5")));
        assertThrows(ArithmeticException.class, () -> ValueCodec.INT.decode(JsonParser.parseString("2147483648")));
    }

    @Test
    void preservesLongPrecision() {
        long value = 9007199254740993L;
        assertEquals(value, ValueCodec.LONG.decode(JsonParser.parseString(ValueCodec.LONG.encode(value).toString())));
    }
}
