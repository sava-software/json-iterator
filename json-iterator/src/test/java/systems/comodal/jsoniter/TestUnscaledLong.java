package systems.comodal.jsoniter;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.Timeout;
import org.junit.jupiter.params.ParameterizedClass;
import org.junit.jupiter.params.provider.FieldSource;
import systems.comodal.jsoniter.factories.JsonIteratorFactory;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.util.Random;

import static java.math.RoundingMode.*;
import static org.junit.jupiter.api.Assertions.*;

@ParameterizedClass
@FieldSource("systems.comodal.jsoniter.TestFactories#FACTORIES")
final class TestUnscaledLong {

  private final JsonIteratorFactory factory;

  TestUnscaledLong(final JsonIteratorFactory factory) {
    this.factory = factory;
  }

  @Test
  void testUnscaled() {
    assertEquals(12300L, factory.create("123").readUnscaledAsLong(2));
    assertEquals(12300L, factory.create("123.").readUnscaledAsLong(2));
    assertEquals(12300L, factory.create("123.0").readUnscaledAsLong(2));
    assertEquals(12300L, factory.create("123.00").readUnscaledAsLong(2));
    assertEquals(12345L, factory.create("123.45").readUnscaledAsLong(2));
    assertEquals(12345L, factory.create("123.456").readUnscaledAsLong(2));

    assertEquals(0L, factory.create("0.0").readUnscaledAsLong(2));
    assertEquals(0L, factory.create("0.00").readUnscaledAsLong(2));
    assertEquals(4L, factory.create("0.045").readUnscaledAsLong(2));
    assertEquals(45L, factory.create("0.45").readUnscaledAsLong(2));
    assertEquals(45L, factory.create("0.456").readUnscaledAsLong(2));

    assertEquals(12300L, factory.create("\"123\"").readUnscaledAsLong(2));
    assertEquals(12300L, factory.create("\"123.\"").readUnscaledAsLong(2));
    assertEquals(12300L, factory.create("\"123.0\"").readUnscaledAsLong(2));
    assertEquals(12300L, factory.create("\"123.00\"").readUnscaledAsLong(2));
    assertEquals(12345L, factory.create("\"123.45\"").readUnscaledAsLong(2));
    assertEquals(12345L, factory.create("\"123.456\"").readUnscaledAsLong(2));

    assertEquals(0L, factory.create("\"0.0\"").readUnscaledAsLong(2));
    assertEquals(0L, factory.create("\"0.00\"").readUnscaledAsLong(2));
    assertEquals(4L, factory.create("\"0.045\"").readUnscaledAsLong(2));
    assertEquals(45L, factory.create("\"0.45\"").readUnscaledAsLong(2));
    assertEquals(45L, factory.create("\"0.456\"").readUnscaledAsLong(2));

    var ji = factory.create("[\"123\",123]");
    assertEquals(123000L, ji.openArray().readUnscaledAsLong(3));
    assertEquals(123000L, ji.continueArray().readUnscaledAsLong(3));

    ji = factory.create("[\"123.\",123.]");
    assertEquals(123000L, ji.openArray().readUnscaledAsLong(3));
    assertEquals(123000L, ji.continueArray().readUnscaledAsLong(3));

    ji = factory.create("[\"123.0\",123.0]");
    assertEquals(123000L, ji.openArray().readUnscaledAsLong(3));
    assertEquals(123000L, ji.continueArray().readUnscaledAsLong(3));

    ji = factory.create("[\"123.00\",123.00]");
    assertEquals(123000L, ji.openArray().readUnscaledAsLong(3));
    assertEquals(123000L, ji.continueArray().readUnscaledAsLong(3));

    ji = factory.create("[\"123.45\",123.45]");
    assertEquals(123450L, ji.openArray().readUnscaledAsLong(3));
    assertEquals(123450L, ji.continueArray().readUnscaledAsLong(3));

    ji = factory.create("[\"123.4567\",123.4567]");
    assertEquals(123456L, ji.openArray().readUnscaledAsLong(3));
    assertEquals(123456L, ji.continueArray().readUnscaledAsLong(3));

    ji = factory.create("[\"0.0\",0.0]");
    assertEquals(0L, ji.openArray().readUnscaledAsLong(3));
    assertEquals(0L, ji.continueArray().readUnscaledAsLong(3));

    ji = factory.create("[\"0.00\",0.00]");
    assertEquals(0L, ji.openArray().readUnscaledAsLong(3));
    assertEquals(0L, ji.continueArray().readUnscaledAsLong(3));

    ji = factory.create("[\"0.045\",0.045]");
    assertEquals(45L, ji.openArray().readUnscaledAsLong(3));
    assertEquals(45L, ji.continueArray().readUnscaledAsLong(3));

    ji = factory.create("[\"0.45\",0.45]");
    assertEquals(450L, ji.openArray().readUnscaledAsLong(3));
    assertEquals(450L, ji.continueArray().readUnscaledAsLong(3));

    ji = factory.create("[\"0.456\",0.456]");
    assertEquals(456L, ji.openArray().readUnscaledAsLong(3));
    assertEquals(456L, ji.continueArray().readUnscaledAsLong(3));

    ji = factory.create("[\"45e2\",45E2]");
    assertEquals(4500_000L, ji.openArray().readUnscaledAsLong(3));
    assertEquals(4500_000L, ji.continueArray().readUnscaledAsLong(3));

    ji = factory.create("[\"45e-2\",45E-2]");
    assertEquals(450L, ji.openArray().readUnscaledAsLong(3));
    assertEquals(450L, ji.continueArray().readUnscaledAsLong(3));

    ji = factory.create("[\"0.45e2\",0.45E2]");
    assertEquals(45_000L, ji.openArray().readUnscaledAsLong(3));
    assertEquals(45_000L, ji.continueArray().readUnscaledAsLong(3));

    ji = factory.create("[\"1.45e2\",1.45E2]");
    assertEquals(145_000L, ji.openArray().readUnscaledAsLong(3));
    assertEquals(145_000L, ji.continueArray().readUnscaledAsLong(3));

    ji = factory.create("[\"1.456789e2\",1.456789E2]");
    assertEquals(145_678L, ji.openArray().readUnscaledAsLong(3));
    assertEquals(145_678L, ji.continueArray().readUnscaledAsLong(3));

    ji = factory.create("[\"0.45e-2\",0.45E-2]");
    assertEquals(4L, ji.openArray().readUnscaledAsLong(3));
    assertEquals(4L, ji.continueArray().readUnscaledAsLong(3));

    ji = factory.create("[\"1.45e-2\",1.45E-2]");
    assertEquals(14L, ji.openArray().readUnscaledAsLong(3));
    assertEquals(14L, ji.continueArray().readUnscaledAsLong(3));
  }

  @Test
  void testNegative() {
    assertEquals(-12345L, factory.create("-123.45").readUnscaledAsLong(2));
    assertEquals(-12345L, factory.create("\"-123.45\"").readUnscaledAsLong(2));
  }

  @Test
  void testBareAndTrailingZero() {
    assertEquals(0L, factory.create("0").readUnscaledAsLong(2));

    var ji = factory.create("[0,7]");
    ji.openArray();
    assertEquals(0L, ji.readUnscaledAsLong(2));
    assertEquals(7, ji.continueArray().readInt());
    ji.closeArray();

    ji = factory.create("[\"0\",7]");
    ji.openArray();
    assertEquals(0L, ji.readUnscaledAsLong(2));
    assertEquals(7, ji.continueArray().readInt());
    ji.closeArray();
  }

  @Test
  void testNegativeExponentWithoutFraction() {
    assertEquals(15L, factory.create("1500e-2").readUnscaledAsLong(0));
    assertEquals(15L, factory.create("\"1500e-2\"").readUnscaledAsLong(0));
  }

  @Test
  void testExponentBelowScale() {
    assertEquals(0L, factory.create("1.5e-3").readUnscaledAsLong(1));
    assertEquals(0L, factory.create("\"1.5e-3\"").readUnscaledAsLong(1));
  }

  @Test
  void testLongBoundaries() {
    assertEquals(Long.MAX_VALUE, factory.create("9.223372036854775807").readUnscaledAsLong(18));
    assertEquals(9223372036854775800L, factory.create("922337203685477580").readUnscaledAsLong(1));

    // one past Long.MAX_VALUE in unscaled digits, through each overflow arm
    assertThrows(JsonException.class, () -> factory.create("9.223372036854775809").readUnscaledAsLong(18));
    assertThrows(JsonException.class, () -> factory.create("1.8446744073709551620").readUnscaledAsLong(19));
    assertThrows(JsonException.class, () -> factory.create("1844674407370955162").readUnscaledAsLong(1));
    assertThrows(JsonException.class, () -> factory.create("922337203685477580.8").readUnscaledAsLong(1));

    final var overflow = assertThrows(JsonException.class, () -> factory.create("9223372036854775808").readUnscaledAsLong(2));
    assertEquals("readUnscaledAsLong", overflow.op());
  }

  @Test
  void testRejectsNonNumericValue() {
    final var ex = assertThrows(JsonException.class, () -> factory.create("true").readUnscaledAsLong(2));
    assertEquals("readUnscaledAsLong", ex.op());
    assertTrue(ex.getMessage().contains("Must be a number"), ex.getMessage());
  }

  /// The table in [RoundingMode]'s documentation: each input rounded to a whole
  /// number with UP, DOWN, CEILING, FLOOR, HALF_UP, HALF_DOWN, HALF_EVEN and
  /// UNNECESSARY, where null means UNNECESSARY rejects it.
  private static final Object[][] ROUNDING_TABLE = {
      {"5.5", 6L, 5L, 6L, 5L, 6L, 5L, 6L, null},
      {"2.5", 3L, 2L, 3L, 2L, 3L, 2L, 2L, null},
      {"1.6", 2L, 1L, 2L, 1L, 2L, 2L, 2L, null},
      {"1.1", 2L, 1L, 2L, 1L, 1L, 1L, 1L, null},
      {"1.0", 1L, 1L, 1L, 1L, 1L, 1L, 1L, 1L},
      {"-1.0", -1L, -1L, -1L, -1L, -1L, -1L, -1L, -1L},
      {"-1.1", -2L, -1L, -1L, -2L, -1L, -1L, -1L, null},
      {"-1.6", -2L, -1L, -1L, -2L, -2L, -2L, -2L, null},
      {"-2.5", -3L, -2L, -2L, -3L, -3L, -2L, -2L, null},
      {"-5.5", -6L, -5L, -5L, -6L, -6L, -5L, -6L, null},
  };

  @Test
  void testRoundingModeTable() {
    final RoundingMode[] modes = {UP, DOWN, CEILING, FLOOR, HALF_UP, HALF_DOWN, HALF_EVEN, UNNECESSARY};
    for (final var row : ROUNDING_TABLE) {
      final var value = (String) row[0];
      final var sign = value.startsWith("-") ? "-" : "";
      final var digits = value.replace("-", "").replace(".", "");
      // The same value as written, with an exponent, as a string, and two places
      // further right at scale 2, where the digit that decides is deeper in the fraction.
      final String[] json = {value, sign + digits + "e-1", '"' + value + '"', sign + "0.0" + digits};
      final int[] scale = {0, 0, 0, 2};
      for (int m = 0; m < modes.length; ++m) {
        final var mode = modes[m];
        final var expected = (Long) row[m + 1];
        for (int f = 0; f < json.length; ++f) {
          final var form = json[f];
          final int s = scale[f];
          if (expected == null) {
            assertThrows(JsonException.class, () -> factory.create(form).readUnscaledAsLong(s, mode), () -> form + " " + mode);
          } else {
            assertEquals(expected, factory.create(form).readUnscaledAsLong(s, mode), () -> form + " " + mode);
          }
        }
      }
    }
  }

  /// BigDecimal is the reference: the value moved `scale` places right, rounded
  /// with `mode`, or null when that is not exact under UNNECESSARY or does not fit
  /// in a long.
  private static Long reference(final String number, final int scale, final RoundingMode mode) {
    try {
      return new BigDecimal(number).movePointRight(scale).setScale(0, mode).longValueExact();
    } catch (final ArithmeticException e) {
      return null;
    }
  }

  /// Digits biased towards 0, 5 and 9, where rounding and the long limit decide.
  private static char randomDigit(final Random random) {
    return switch (random.nextInt(5)) {
      case 0 -> '0';
      case 1 -> '5';
      case 2 -> '9';
      default -> (char) ('0' + random.nextInt(10));
    };
  }

  private static String randomNumber(final Random random) {
    final var number = new StringBuilder();
    if (random.nextBoolean()) {
      number.append('-');
    }
    final int intDigits = random.nextInt(22);
    if (intDigits == 0) {
      number.append('0');
    } else {
      number.append((char) ('1' + random.nextInt(9)));
      for (int i = 1; i < intDigits; ++i) {
        number.append(randomDigit(random));
      }
    }
    if (random.nextInt(3) != 0) {
      number.append('.');
      for (int i = random.nextInt(22); i > 0; --i) {
        number.append(randomDigit(random));
      }
    }
    if (random.nextInt(3) == 0) {
      number.append(random.nextBoolean() ? 'e' : 'E');
      switch (random.nextInt(3)) {
        case 0 -> number.append('+');
        case 1 -> number.append('-');
        default -> {
        }
      }
      number.append(random.nextInt(45));
    }
    return number.toString();
  }

  @Test
  void testEveryRoundingModeMatchesBigDecimal() {
    final var random = new Random(20261202);
    for (int n = 0; n < 3_000; ++n) {
      final var number = randomNumber(random);
      final var json = (n & 1) == 0 ? number : '"' + number + '"';
      final int scale = random.nextInt(24);
      for (final var mode : RoundingMode.values()) {
        final var expected = reference(number, scale, mode);
        if (expected == null) {
          assertThrows(JsonException.class, () -> factory.create(json).readUnscaledAsLong(scale, mode),
              () -> json + " at scale " + scale + " with " + mode);
        } else {
          assertEquals(expected, factory.create(json).readUnscaledAsLong(scale, mode),
              () -> json + " at scale " + scale + " with " + mode);
        }
      }
    }
  }

  @Test
  void testTruncatesByDefault() {
    for (final var number : new String[]{"123.456", "-123.456", "0.999", "-0.999", "1.5e-1", "\"9.99\""}) {
      assertEquals(factory.create(number).readUnscaledAsLong(2, DOWN), factory.create(number).readUnscaledAsLong(2), number);
    }
  }

  @Test
  void testExponentWithPlusSign() {
    assertEquals(10_000L, factory.create("1e+2").readUnscaledAsLong(2));
    assertEquals(15L, factory.create("1.5E+1").readUnscaledAsLong(0));
    assertEquals(10_000L, factory.create("\"1e+2\"").readUnscaledAsLong(2));
    final var ji = factory.create("[1e+2,7]");
    assertEquals(100L, ji.openArray().readUnscaledAsLong(0));
    assertEquals(7, ji.continueArray().readInt());
  }

  @Test
  void testExponentNeedsDigits() {
    for (final var number : new String[]{"1e", "1E", "1e+", "1e-", "1e 5", "1.5e", "[1e,7]"}) {
      assertThrows(JsonException.class, () -> {
        final var ji = factory.create(number);
        if (number.startsWith("[")) {
          ji.openArray();
        }
        ji.readUnscaledAsLong(2);
      }, number);
    }
  }

  @Test
  void testZeroWithAnExponent() {
    for (final var number : new String[]{"0e1", "0E0", "-0e5", "0.0e5", "0.000e-3", "\"0e1\""}) {
      assertEquals(0L, factory.create(number).readUnscaledAsLong(0), number);
      assertEquals(0L, factory.create(number).readUnscaledAsLong(2), number);
      assertEquals(0L, factory.create(number).readUnscaledAsLong(2, UP), number);
    }
  }

  @Test
  void testDroppedDigitsDoNotCountAgainstTheLimit() {
    assertEquals(1_000_000_000_000_000_000L, factory.create("1000000000000000000.5").readUnscaledAsLong(0));
    assertEquals(1_000_000_000_000_000_012L, factory.create("10000000000000000.123").readUnscaledAsLong(2));
    assertEquals(1_234_567_890_123_456L, factory.create("123456789012345678901e-5").readUnscaledAsLong(0));
    assertEquals(Long.MAX_VALUE, factory.create("9223372036854775807.9").readUnscaledAsLong(0));
    assertEquals(Long.MIN_VALUE, factory.create("-9223372036854775808.9").readUnscaledAsLong(0));
    assertEquals(Long.MIN_VALUE, factory.create("-9223372036854775808.9").readUnscaledAsLong(0, CEILING));
    // rounding away from zero is what no longer fits
    assertThrows(JsonException.class, () -> factory.create("9223372036854775807.9").readUnscaledAsLong(0, UP));
    assertThrows(JsonException.class, () -> factory.create("-9223372036854775808.9").readUnscaledAsLong(0, FLOOR));
  }

  @Test
  void testExponentsPastTheIntRange() {
    // scale + exponent passes Integer.MAX_VALUE: the value cannot fit in a long
    for (final var number : new String[]{"1e2147483646", "1.5e2147483647", "12e2147483646", "1e2147483648", "1e99999999999"}) {
      final var ex = assertThrows(JsonException.class, () -> factory.create(number).readUnscaledAsLong(2), number);
      assertTrue(ex.getMessage().contains("too large"), ex.getMessage());
    }
    // 2^64: an exponent added up in a long without a limit would wrap to 0
    assertThrows(JsonException.class, () -> factory.create("1e18446744073709551616").readUnscaledAsLong(0));
    assertThrows(JsonException.class, () -> factory.create("1").readUnscaledAsLong(Integer.MAX_VALUE));
    assertThrows(JsonException.class, () -> factory.create("1e1").readUnscaledAsLong(Integer.MAX_VALUE));
    // zero stays zero, however large the exponent or scale
    assertEquals(0L, factory.create("0e2147483647").readUnscaledAsLong(2));
    assertEquals(0L, factory.create("-0.000e99999999999").readUnscaledAsLong(2));
    assertEquals(0L, factory.create("0").readUnscaledAsLong(Integer.MAX_VALUE));
  }

  /// The first four of these each took seconds of CPU while every power of ten
  /// was divided away one at a time; together they would pass the timeout.
  @Test
  @Timeout(10)
  void testVeryNegativeExponentsAreQuick() {
    assertEquals(0L, factory.create("1e-2147483647").readUnscaledAsLong(0));
    assertEquals(0L, factory.create("1.5e-2147483648").readUnscaledAsLong(2));
    assertEquals(1L, factory.create("1e-2147483647").readUnscaledAsLong(0, UP));
    assertEquals(-1L, factory.create("-1e-2147483648").readUnscaledAsLong(0, FLOOR));
    assertEquals(0L, factory.create("5e-99999999999").readUnscaledAsLong(2, HALF_UP));
    assertEquals(1L, factory.create("5e-99999999999").readUnscaledAsLong(2, CEILING));
  }

  @Test
  void testNegativeScaleIsRejectedBeforeReading() {
    final var ji = factory.create("123.45");
    final var ex = assertThrows(IllegalArgumentException.class, () -> ji.readUnscaledAsLong(-1));
    assertTrue(ex.getMessage().contains("-1"), ex.getMessage());
    assertThrows(IllegalArgumentException.class, () -> ji.readUnscaledAsLong(Integer.MIN_VALUE, HALF_UP));
    // nothing was read
    assertEquals(12_345L, ji.readUnscaledAsLong(2));
  }

  @Test
  void testNullRoundingModeIsRejectedBeforeReading() {
    final var ji = factory.create("123.45");
    assertThrows(NullPointerException.class, () -> ji.readUnscaledAsLong(2, null));
    assertEquals(12_345L, ji.readUnscaledAsLong(2));
  }

  @Test
  void testUnnecessaryRejectsOnlyDroppedNonzeroDigits() {
    assertEquals(15L, factory.create("1.50").readUnscaledAsLong(1, UNNECESSARY));
    assertEquals(15L, factory.create("1.5000e0").readUnscaledAsLong(1, UNNECESSARY));
    assertEquals(150L, factory.create("15").readUnscaledAsLong(1, UNNECESSARY));
    final var ex = assertThrows(JsonException.class, () -> factory.create("1.55").readUnscaledAsLong(1, UNNECESSARY));
    assertEquals("readUnscaledAsLong", ex.op());
    assertThrows(JsonException.class, () -> factory.create("1.5000001").readUnscaledAsLong(1, UNNECESSARY));
    assertThrows(JsonException.class, () -> factory.create("15e-1").readUnscaledAsLong(0, UNNECESSARY));
  }

  @Test
  void testNumericStringMustCloseAfterTheNumber() {
    // only whitespace may follow the number inside the string, as with readInt
    assertEquals(150L, factory.create("\" 1.5 \"").readUnscaledAsLong(2));
    for (final var json : new String[]{"\"12x\"", "\"1\\u0032\"", "\"1.5e2x\"", "\"1 2\"", "\"0", "\"-0", "\"12"}) {
      assertThrows(JsonException.class, () -> factory.create(json).readUnscaledAsLong(0), json);
      assertThrows(JsonException.class, () -> factory.create('[' + json + ",7]").openArray().readUnscaledAsLong(0), json);
    }
    final var ji = factory.create("[\"12\",7]");
    assertEquals(12L, ji.openArray().readUnscaledAsLong(0));
    assertEquals(7, ji.continueArray().readInt());
  }

  @Test
  void testRejectsMalformedNumbers() {
    // no digit where one must be, and leading zeros, which JSON does not allow
    for (final var json : new String[]{"-", "--1", "-.5", "-x", "-e5", "\"\"", "\"x\"", "\"-\"", "\"-x\"",
        "00", "01", "0123", "-01", "-00.5", "\"0123\""}) {
      assertThrows(JsonException.class, () -> factory.create(json).readUnscaledAsLong(2), json);
      assertThrows(JsonException.class, () -> factory.create(json).readUnscaledAsLong(2, HALF_UP), json);
    }
  }
}
