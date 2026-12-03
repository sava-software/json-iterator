package systems.comodal.jsoniter;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedClass;
import org.junit.jupiter.params.provider.FieldSource;
import systems.comodal.jsoniter.factories.JsonIteratorFactory;

import java.math.BigDecimal;
import java.time.Instant;

import static java.math.BigDecimal.ZERO;
import static java.time.Instant.ofEpochSecond;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

@ParameterizedClass
@FieldSource("systems.comodal.jsoniter.TestFactories#FACTORIES")
final class TestFloat {

  private final JsonIteratorFactory factory;

  TestFloat(final JsonIteratorFactory factory) {
    this.factory = factory;
  }

  @Test
  void testStripTrailingZeroes() {
    assertNull(factory.create("\"\"").readBigDecimalDropZeroes());

    var expected = new BigDecimal("123.456");
    assertEquals(expected, factory.create("123.456").readBigDecimalDropZeroes());
    assertEquals(expected, factory.create("123.4560").readBigDecimalDropZeroes());
    assertEquals(expected, factory.create("123.45600").readBigDecimalDropZeroes());
    assertEquals(expected, factory.create("123.456000").readBigDecimalDropZeroes());
    assertEquals(expected, factory.create("123.456000000000").readBigDecimalDropZeroes());
    assertEquals(expected, factory.create("0123.456").readBigDecimalDropZeroes());
    assertEquals(expected, factory.create("0123.4560").readBigDecimalDropZeroes());
    assertEquals(expected, factory.create("0123.45600").readBigDecimalDropZeroes());
    assertEquals(expected, factory.create("0123.456000").readBigDecimalDropZeroes());
    assertEquals(expected, factory.create("0123.456000000000").readBigDecimalDropZeroes());

    assertEquals(new BigDecimal("123456"), factory.create("123456").readBigDecimalDropZeroes());
    assertEquals(new BigDecimal("1234560"), factory.create("1234560").readBigDecimalDropZeroes());
    assertEquals(new BigDecimal("12345600"), factory.create("12345600").readBigDecimalDropZeroes());
    assertEquals(new BigDecimal("123456000"), factory.create("123456000").readBigDecimalDropZeroes());
    assertEquals(new BigDecimal("123456000000000"), factory.create("123456000000000").readBigDecimalDropZeroes());
    assertEquals(new BigDecimal("123456"), factory.create("000123456").readBigDecimalDropZeroes());
    assertEquals(new BigDecimal("1234560"), factory.create("0001234560").readBigDecimalDropZeroes());
    assertEquals(new BigDecimal("12345600"), factory.create("00012345600").readBigDecimalDropZeroes());
    assertEquals(new BigDecimal("123456000"), factory.create("000123456000").readBigDecimalDropZeroes());
    assertEquals(new BigDecimal("123456000000000"), factory.create("000123456000000000").readBigDecimalDropZeroes());

    expected = new BigDecimal("0.123456");
    assertEquals(expected, factory.create("0.123456").readBigDecimalDropZeroes());
    assertEquals(expected, factory.create("0.1234560").readBigDecimalDropZeroes());
    assertEquals(expected, factory.create("0.12345600").readBigDecimalDropZeroes());
    assertEquals(expected, factory.create("0.123456000").readBigDecimalDropZeroes());
    assertEquals(expected, factory.create("0.123456000000000").readBigDecimalDropZeroes());
    assertEquals(expected, factory.create("00.123456").readBigDecimalDropZeroes());
    assertEquals(expected, factory.create("00.1234560").readBigDecimalDropZeroes());
    assertEquals(expected, factory.create("00.12345600").readBigDecimalDropZeroes());
    assertEquals(expected, factory.create("00.123456000").readBigDecimalDropZeroes());
    assertEquals(expected, factory.create("00.123456000000000").readBigDecimalDropZeroes());

    expected = new BigDecimal("123");
    assertEquals(expected, factory.create("123.").readBigDecimalDropZeroes());
    assertEquals(expected, factory.create("123.0").readBigDecimalDropZeroes());
    assertEquals(expected, factory.create("123.00").readBigDecimalDropZeroes());
    assertEquals(expected, factory.create("123.000").readBigDecimalDropZeroes());
    assertEquals(expected, factory.create("123.000000000").readBigDecimalDropZeroes());
    assertEquals(expected, factory.create("000123.0").readBigDecimalDropZeroes());
    assertEquals(expected, factory.create("000123.00").readBigDecimalDropZeroes());
    assertEquals(expected, factory.create("000123.000").readBigDecimalDropZeroes());
    assertEquals(expected, factory.create("000123.000000000").readBigDecimalDropZeroes());

    assertEquals(ZERO, factory.create("0").readBigDecimalDropZeroes());
    assertEquals(ZERO, factory.create("0.").readBigDecimalDropZeroes());
    assertEquals(ZERO, factory.create("0.0").readBigDecimalDropZeroes());
    assertEquals(ZERO, factory.create("0.00").readBigDecimalDropZeroes());
    assertEquals(ZERO, factory.create("0.000").readBigDecimalDropZeroes());
    assertEquals(ZERO, factory.create("0.000000000").readBigDecimalDropZeroes());
    assertEquals(ZERO, factory.create("00000").readBigDecimalDropZeroes());
    assertEquals(ZERO, factory.create("00000.").readBigDecimalDropZeroes());
    assertEquals(ZERO, factory.create("00000.0").readBigDecimalDropZeroes());
  }

  @Test
  void testReadMaxDouble() {
    var maxDouble = "1.7976931348623157e+308";
    assertEquals(maxDouble, factory.create(maxDouble).readNumberAsString());

    assertEquals(maxDouble, factory.create("\"1.7976931348623157e+308\"").readNumberOrNumberString());
  }

  @Test
  void testApplyNumberChars() {
    final CharBufferFunction<Instant> fractionalEpochParser = (buf, offset, len) -> {
      final int end = offset + len;
      long seconds = 0;
      for (char c; offset < end; ) {
        if ((c = buf[offset++]) == '.') {
          int i = end - offset;
          long nanoAdjustment = 0;
          do {
            nanoAdjustment *= 10;
            nanoAdjustment += Character.digit(buf[offset++], 10);
          } while (offset < end);
          while (i++ < 9) {
            nanoAdjustment *= 10;
          }
          return ofEpochSecond(seconds, nanoAdjustment);
        }
        seconds *= 10;
        seconds += Character.digit(c, 10);
      }
      return ofEpochSecond(seconds);
    };

    var factionalEpoch = "1567130406.123";
    var instant = factory.create(factionalEpoch).applyNumberChars(fractionalEpochParser);
    assertEquals(ofEpochSecond(1567130406L, 123_000_000L), instant);

    factionalEpoch = "1567130406.123456789";
    instant = factory.create(factionalEpoch).applyNumberChars(fractionalEpochParser);
    assertEquals(ofEpochSecond(1567130406L, 123_456_789L), instant);

    factionalEpoch = "1567130406";
    instant = factory.create(factionalEpoch).applyNumberChars(fractionalEpochParser);
    assertEquals(ofEpochSecond(1567130406L), instant);
  }

  @Test
  void test_positive_negative() {
    // positive
    assertEquals(12.3f, factory.create("12.3,").readFloat());
    assertEquals(729212.0233f, factory.create("729212.0233,").readFloat());
    assertEquals(12.3d, factory.create("12.3,").readDouble());
    assertEquals(729212.0233d, factory.create("729212.0233,").readDouble());
    // negative
    assertEquals(-12.3f, factory.create("-12.3,").readFloat());
    assertEquals(-12.3d, factory.create("-12.3,").readDouble());
  }

  @Test
  void test_long_double() {
    assertEquals(4593560419846153055d, factory.create("4593560419846153055").readDouble());
  }

  @Test
  void test_ieee_754() {
    assertEquals(0.00123f, factory.create("123e-5,").readFloat());
    assertEquals(0.00123d, factory.create("123e-5,").readDouble());
  }

  @Test
  void test_decimal_places() {
    assertEquals(Long.MAX_VALUE, factory.create("9223372036854775807,").readFloat());
    assertEquals(Long.MAX_VALUE, factory.create("9223372036854775807,").readDouble());
    assertEquals(Long.MIN_VALUE, factory.create("-9223372036854775808,").readDouble());
    assertEquals(9923372036854775807f, factory.create("9923372036854775807,").readFloat());
    assertEquals(-9923372036854775808f, factory.create("-9923372036854775808,").readFloat());
    assertEquals(9923372036854775807d, factory.create("9923372036854775807,").readDouble());
    assertEquals(-9923372036854775808d, factory.create("-9923372036854775808,").readDouble());
    assertEquals(720368.54775807f, factory.create("720368.54775807,").readFloat());
    assertEquals(-720368.54775807f, factory.create("-720368.54775807,").readFloat());
    assertEquals(720368.54775807d, factory.create("720368.54775807,").readDouble());
    assertEquals(-720368.54775807d, factory.create("-720368.54775807,").readDouble());
    assertEquals(72036.854775807f, factory.create("72036.854775807,").readFloat());
    assertEquals(72036.854775807d, factory.create("72036.854775807,").readDouble());
    assertEquals(720368.547758075f, factory.create("720368.547758075,").readFloat());
    assertEquals(720368.547758075d, factory.create("720368.547758075,").readDouble());
  }

  @Test
  void test_combination_of_dot_and_exponent() {
    assertEquals(Double.parseDouble("8.37377E9"), factory.create("8.37377E9").readDouble());
    assertEquals(Float.parseFloat("8.37377E9"), factory.create("8.37377E9").readFloat());
    assertEquals(Double.parseDouble("8.37377E9"), factory.create("8.37377E9").readFloat(), 1000d);
  }

  @Test
  void testReadBigDecimalStripTrailingZeroesCornerCase() {
    final var json = "{\"U\":\"2019-02-25T02:57:39.118962Z\",\"f\":\"1\"}";
    final var ji = factory.create(json);
    assertEquals("2019-02-25T02:57:39.118962Z", ji.skipObjField().readString());
    assertEquals(BigDecimal.ONE, ji.skipObjField().readBigDecimalDropZeroes());
  }

  @Test
  void testBigDecimal() {
    assertNull(factory.create("\"\"").readBigDecimal());

    assertEquals(new BigDecimal("100.100"), factory.create("100.100").readBigDecimal());
    assertEquals(new BigDecimal("100.1"), factory.create("100.1000").readBigDecimalDropZeroes());
    assertEquals(new BigDecimal("100"), factory.create("100.000").readBigDecimalDropZeroes());
    assertEquals(new BigDecimal("1000"), factory.create("1000").readBigDecimalDropZeroes());
    assertEquals(BigDecimal.ONE.movePointRight(10).toPlainString(), factory.create("1e10").readBigDecimalDropZeroes().toPlainString());
    assertEquals(ZERO, factory.create("0000").readBigDecimalDropZeroes());
    assertEquals(ZERO, factory.create("0.000").readBigDecimalDropZeroes());
    assertEquals(ZERO, factory.create("0.0").readBigDecimalDropZeroes());
    assertEquals(ZERO, factory.create("0.").readBigDecimalDropZeroes());

    assertEquals(new BigDecimal("100.100"), factory.create("\"100.100\"").readBigDecimal());
    assertEquals(new BigDecimal("100.1"), factory.create("\"100.1000\"").readBigDecimalDropZeroes());
    assertEquals(new BigDecimal("100"), factory.create("\"100.000\"").readBigDecimalDropZeroes());
    assertEquals(new BigDecimal("1000"), factory.create("\"1000\"").readBigDecimalDropZeroes());
    assertEquals(BigDecimal.ONE.movePointRight(10).toPlainString(), factory.create("\"1e10\"").readBigDecimalDropZeroes().toPlainString());
    assertEquals(ZERO, factory.create("\"0000\"").readBigDecimalDropZeroes());
    assertEquals(ZERO, factory.create("\"0.000\"").readBigDecimalDropZeroes());
    assertEquals(ZERO, factory.create("\"0.0\"").readBigDecimalDropZeroes());
    assertEquals(ZERO, factory.create("\"0.\"").readBigDecimalDropZeroes());
  }

  @Test
  void testInfinity() {
    assertEquals(Double.NEGATIVE_INFINITY, factory.create("\"-Infinity\"").readDouble());
    assertEquals(Float.NEGATIVE_INFINITY, factory.create("\"-Infinity\"").readFloat());
    assertEquals(Double.POSITIVE_INFINITY, factory.create("\"Infinity\"").readDouble());
    assertEquals(Float.POSITIVE_INFINITY, factory.create("\"Infinity\"").readFloat());
    assertEquals(Double.NaN, factory.create("\"NaN\"").readDouble());
    assertEquals(Float.NaN, factory.create("\"NaN\"").readFloat());
  }

  @Test
  void test_read_number_or_number_string_across_value_types() {
    // every caller in this suite passed a quoted number, so only the STRING arm
    // ever ran: the bare-number, null and wrong-type arms had no coverage at all
    assertEquals("123.456", factory.create("123.456").readNumberOrNumberString());
    assertEquals("123.456", factory.create("\"123.456\"").readNumberOrNumberString());
    // null is the value, not the absence of one — "" would read as an empty number
    assertNull(factory.create("null").readNumberOrNumberString());

    // anything else names the op and the type it actually found, rather than
    // silently skipping it and answering null
    final var ji = factory.create("true");
    final var ex = assertThrows(JsonException.class, ji::readNumberOrNumberString);
    assertEquals("readNumberOrNumberString", ex.op());
    assertTrue(ex.getMessage().contains("BOOLEAN"), ex.getMessage());
  }

  /// Longer than the decode buffer a byte source starts with, which has to grow
  /// while the number is read.
  @Test
  void testBigDecimalLongerThanTheStartingBuffer() {
    // each number, and what readBigDecimalDropZeroes gives without its trailing
    // fraction zeros
    final String[][] numbers = {
        {"1".repeat(65), "1".repeat(65)},
        {"-" + "9".repeat(70), "-" + "9".repeat(70)},
        {"12345678901234567890123456789012345678901234567890.12345678901234567890",
            "12345678901234567890123456789012345678901234567890.1234567890123456789"},
        {"0." + "0".repeat(80) + "1", "0." + "0".repeat(80) + "1"},
        {"1." + "5".repeat(70) + "000", "1." + "5".repeat(70)},
        {"115792089237316195423570985008687907853269984665640564039457584007913129639935",
            "115792089237316195423570985008687907853269984665640564039457584007913129639935"}};
    for (final var number : numbers) {
      final var expected = new BigDecimal(number[0]);
      assertEquals(expected, factory.create(number[0]).readBigDecimal(), number[0]);
      assertEquals(expected, factory.create('"' + number[0] + '"').readBigDecimal(), number[0]);
      assertEquals(new BigDecimal(number[1]), factory.create(number[0]).readBigDecimalDropZeroes(), number[0]);
    }
    final var exponent = "1.5" + "0".repeat(100) + "e-3";
    assertEquals(new BigDecimal(exponent), factory.create(exponent).readBigDecimal());
  }

  @Test
  void testDropZeroesReadsOnlyWhatItKeeps() {
    // the Javadoc's examples
    assertEquals(new BigDecimal("123.45"), factory.create("123.4500").readBigDecimalDropZeroes());
    assertEquals(new BigDecimal("123"), factory.create("123.000").readBigDecimalDropZeroes());
    assertEquals("1.50E+10", factory.create("1.50e10").readBigDecimalDropZeroes().toString());
    assertEquals(new BigDecimal("1200"), factory.create("1200").readBigDecimalDropZeroes());
    // with an exponent, read as written, whatever the exponent ends with
    for (final var number : new String[]{"1.5000E2", "1.50e10", "1.50E10", "1500e-2", "1.5000e-3", "-1.2300E1", "0e10", "0.000e2",
        "-0.0E+5", "10e0", "1e10", "1.5E2", "\"1.5000e-3\""}) {
      final var written = number.replace("\"", "");
      assertEquals(new BigDecimal(written), factory.create(number).readBigDecimalDropZeroes(), number);
    }
    // Only zeros after the point, and no digit before it: the text that is left,
    // ".", "-." or "+.", would not parse, but the value is zero
    for (final var number : new String[]{"\".0\"", "\"-.0\"", "\"+.000\"", "-.0"}) {
      assertEquals(ZERO, factory.create(number).readBigDecimalDropZeroes(), number);
    }
    // BigDecimal also reads other decimal digits inside a string, such as U+0660,
    // ARABIC-INDIC DIGIT ZERO, but only the character 0 is dropped
    assertEquals(new BigDecimal("1.0"), factory.create("\"1.\u0660\"").readBigDecimalDropZeroes());
    assertEquals(new BigDecimal("1.50"), factory.create("\"1.5\u06600\"").readBigDecimalDropZeroes());
    assertEquals(new BigDecimal("1.500"), factory.create("\"1.5\u06600\"").readBigDecimal());
    // text that is not a number is still rejected, as readBigDecimal rejects it
    for (final var number : new String[]{"\".\"", "\"-.\"", "\"1.0.0\"", "\".0.0\"", "\"a.0\"", "\"--.0\"",
        "\"1.5\u00e90\""}) {
      assertThrows(NumberFormatException.class, () -> factory.create(number).readBigDecimal(), number);
      assertThrows(NumberFormatException.class, () -> factory.create(number).readBigDecimalDropZeroes(), number);
    }
  }

  /// A number with an exponent is read as written, with no arithmetic on it:
  /// stripping the third would need a scale below Integer.MIN_VALUE, and throws.
  @Test
  @org.junit.jupiter.api.Timeout(10)
  void testDropZeroesWithHugeExponents() {
    assertEquals(new BigDecimal("1e100000"), factory.create("1e100000").readBigDecimalDropZeroes());
    assertEquals(new BigDecimal("1e1000000000"), factory.create("1e1000000000").readBigDecimalDropZeroes());
    assertEquals(new BigDecimal("1000000000e2147483640"),
        factory.create("1000000000e2147483640").readBigDecimalDropZeroes());
    assertEquals(new BigDecimal("1.50000e1000000000"), factory.create("1.50000e1000000000").readBigDecimalDropZeroes());
    assertEquals(new BigDecimal("1.0e-1000000000"), factory.create("1.0e-1000000000").readBigDecimalDropZeroes());
  }
}
