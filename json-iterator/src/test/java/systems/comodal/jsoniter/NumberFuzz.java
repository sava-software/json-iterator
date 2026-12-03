package systems.comodal.jsoniter;

import java.math.BigDecimal;
import java.math.BigInteger;
import java.math.RoundingMode;
import java.nio.charset.StandardCharsets;
import java.util.Objects;
import java.util.function.Supplier;
import java.util.regex.Pattern;

/// Jazzer entry point exercising the integer readers, which take a different
/// path than the double parser (digit-at-a-time accumulation over
/// `peekIntDigitChar` instead of the token scan):
///
/// Several checks use the number at the start of the input, found from the bytes
/// without asking the parser under test: after JSON whitespace, a JSON number, or
/// one with the trailing decimal point the readers accept (`1.`, `1.e5`), that
/// ends the input or is followed by whitespace, `,`, `]` or `}`.
///
/// - `readLong`/`readInt` must agree between the byte and char sourced
///   iterators, and when the raw token is a pure integer the JDK parse of that
///   token must match — including agreeing on overflow rejection. When the
///   number found from the bytes is a pure integer, both sources must read
///   exactly what the JDK parses, and reject only what does not fit.
/// - `readBigDecimal`, `readBigInteger` and `readBigDecimalDropZeroes` can return
///   null, so each result is a value, null or a rejection. On an all-ASCII input
///   the sources must agree on which; otherwise the sources are only compared
///   where both accept. Whatever follows it, for the number found from the bytes
///   both sources must give what `new BigDecimal` and `new BigInteger` give for
///   it, a value or a rejection, and `readBigDecimalDropZeroes` that
///   value as written when it has an exponent and otherwise without the zeros at
///   the end of its fraction, scale included. On every input,
///   `readBigDecimalDropZeroes` must reject exactly what `readBigDecimal` rejects
///   on the same source, return null exactly when it does, and otherwise give the
///   same value at no larger a scale.
/// - `readUnscaledAsLong` must agree between the sources for every rounding mode,
///   on every input, since it only reads ASCII, at scale 0 and at a scale taken
///   from the input's length. For the number found from the bytes, with an
///   exponent of at most 1000 either way, it must also match `BigDecimal`,
///   rejecting exactly what does not fit in a long or is inexact under
///   `UNNECESSARY`. Larger exponents are left to `TestUnscaledLong`, because
///   `BigDecimal` would have to build powers of ten with millions of digits.
///
/// Rejections must be [JsonException] on either path, except that the
/// `BigDecimal` and `BigInteger` readers may also throw `NumberFormatException`,
/// which their constructors throw for a malformed number such as `1e` or, for
/// `BigInteger`, `1.5`. Apart from `readUnscaledAsLong` and the references for
/// the number found from the bytes, acceptance equivalence between the two
/// sources is only enforced for pure-ASCII inputs, where the sources see
/// identical code points.
///
/// Deliberately has no Jazzer imports so it compiles with the regular test sources;
/// the raw `byte[]` signature is all the driver needs.
///
/// Run with `./gradlew :json-iterator:fuzzNumber [-PmaxFuzzTime=<seconds>]`.
public final class NumberFuzz {

  public static void fuzzerTestOneInput(final byte[] data) {
    final char[] chars = new char[data.length];
    for (int i = 0; i < data.length; i++) {
      chars[i] = (char) (data[i] & 0xff);
    }
    final boolean ascii = allAscii(data);
    final String bare = bareNumber(data);

    Long bytesLong = null;
    try {
      bytesLong = JsonIterator.parse(data).readLong();
    } catch (final JsonException expected) {
    }
    Long charsLong = null;
    try {
      charsLong = JsonIterator.parse(chars).readLong();
    } catch (final JsonException expected) {
    }
    checkAgreement("readLong", bytesLong, charsLong, ascii);

    Integer bytesInt = null;
    try {
      bytesInt = JsonIterator.parse(data).readInt();
    } catch (final JsonException expected) {
    }
    Integer charsInt = null;
    try {
      charsInt = JsonIterator.parse(chars).readInt();
    } catch (final JsonException expected) {
    }
    checkAgreement("readInt", bytesInt, charsInt, ascii);

    // JDK oracle over the raw token, applicable when the whole token is a pure
    // integer (readLong legitimately stops at '.', 'e', etc.)
    if (bytesLong != null) {
      final String token = numberToken(data);
      if (token != null && isPureInteger(token)) {
        final long reference;
        try {
          reference = Long.parseLong(token);
        } catch (final NumberFormatException overflow) {
          throw new IllegalStateException(
              "readLong accepted an overflowing token '" + token + "' as " + bytesLong);
        }
        if (reference != bytesLong) {
          throw new IllegalStateException(String.format(
              "readLong disagrees with Long.parseLong for '%s': %s vs %s", token, bytesLong, reference));
        }
      }
    }
    if (bytesInt != null) {
      final String token = numberToken(data);
      if (token != null && isPureInteger(token)) {
        final int reference;
        try {
          reference = Integer.parseInt(token);
        } catch (final NumberFormatException overflow) {
          throw new IllegalStateException(
              "readInt accepted an overflowing token '" + token + "' as " + bytesInt);
        }
        if (reference != bytesInt) {
          throw new IllegalStateException(String.format(
              "readInt disagrees with Integer.parseInt for '%s': %s vs %s", token, bytesInt, reference));
        }
      }
    }

    // and the other way round: a pure integer found from the bytes must be read
    // whenever it fits, on both sources, so a reader that rejected it is caught
    if (bare != null && isPureInteger(bare)) {
      Long longReference = null;
      try {
        longReference = Long.parseLong(bare);
      } catch (final NumberFormatException tooLarge) {
      }
      Integer intReference = null;
      try {
        intReference = Integer.parseInt(bare);
      } catch (final NumberFormatException tooLarge) {
      }
      // these readers never return null, so null here means rejected
      checkReference("readLong", bare, rejectedIfNull(longReference), rejectedIfNull(bytesLong),
          rejectedIfNull(charsLong));
      checkReference("readInt", bare, rejectedIfNull(intReference), rejectedIfNull(bytesInt),
          rejectedIfNull(charsInt));
    }

    // The BigDecimal readers can return null, so a result is a value, null or REJECTED
    final Object bytesBigDecimal = outcome(() -> JsonIterator.parse(data).readBigDecimal());
    final Object charsBigDecimal = outcome(() -> JsonIterator.parse(chars).readBigDecimal());
    checkOutcomes("readBigDecimal", bytesBigDecimal, charsBigDecimal, ascii);
    final Object bytesBigInteger = outcome(() -> JsonIterator.parse(data).readBigInteger());
    final Object charsBigInteger = outcome(() -> JsonIterator.parse(chars).readBigInteger());
    checkOutcomes("readBigInteger", bytesBigInteger, charsBigInteger, ascii);
    final Object bytesDropped = outcome(() -> JsonIterator.parse(data).readBigDecimalDropZeroes());
    final Object charsDropped = outcome(() -> JsonIterator.parse(chars).readBigDecimalDropZeroes());
    checkOutcomes("readBigDecimalDropZeroes", bytesDropped, charsDropped, ascii);
    checkDropped("bytes", bytesDropped, bytesBigDecimal);
    checkDropped("chars", charsDropped, charsBigDecimal);
    if (bare != null) {
      // what BigDecimal makes of the bytes themselves, independent of both readers
      final Object read = outcome(() -> new BigDecimal(bare));
      final Object dropped = read instanceof BigDecimal value && bare.indexOf('e') < 0 && bare.indexOf('E') < 0
          ? withoutFractionZeros(value)
          : read;
      checkReference("readBigDecimal", bare, read, bytesBigDecimal, charsBigDecimal);
      checkReference("readBigInteger", bare, outcome(() -> new BigInteger(bare)), bytesBigInteger, charsBigInteger);
      checkReference("readBigDecimalDropZeroes", bare, dropped, bytesDropped, charsDropped);
    }

    final BigDecimal tokenValue = bare != null && smallExponent(bare) ? bigDecimalOrNull(bare) : null;
    for (final int scale : new int[]{0, data.length % 25}) {
      for (final var mode : RoundingMode.values()) {
        Long bytesUnscaled = null;
        try {
          bytesUnscaled = JsonIterator.parse(data).readUnscaledAsLong(scale, mode);
        } catch (final JsonException expected) {
        }
        Long charsUnscaled = null;
        try {
          charsUnscaled = JsonIterator.parse(chars).readUnscaledAsLong(scale, mode);
        } catch (final JsonException expected) {
        }
        // it only reads ASCII, so the sources must agree even when other bytes follow
        checkAgreement("readUnscaledAsLong(" + scale + ", " + mode + ")", bytesUnscaled, charsUnscaled, true);
        if (tokenValue != null) {
          final Long reference = unscaledReference(tokenValue, scale, mode);
          if (!Objects.equals(reference, bytesUnscaled)) {
            throw new IllegalStateException(String.format(
                "readUnscaledAsLong(%d, %s) of '%s' is %s, BigDecimal gives %s", scale, mode, bare,
                bytesUnscaled == null ? "rejected" : bytesUnscaled, reference == null ? "rejected" : reference));
          }
        }
      }
    }
  }

  private static final Object REJECTED = new Object() {
    @Override
    public String toString() {
      return "rejected";
    }
  };

  /// The reader's result, which may be null, or REJECTED.
  private static Object outcome(final Supplier<?> read) {
    try {
      return read.get();
    } catch (final JsonException | NumberFormatException rejected) {
      return REJECTED;
    }
  }

  /// The two sources must give the same value, null or rejection. Outside ASCII
  /// the char source sees other code points, so only two accepted results are
  /// compared.
  private static void checkOutcomes(final String op, final Object bytes, final Object chars, final boolean ascii) {
    if ((ascii || (bytes != REJECTED && chars != REJECTED)) && !Objects.equals(bytes, chars)) {
      throw new IllegalStateException(op + " sources disagree: bytes " + bytes + ", chars " + chars);
    }
  }

  private static Object rejectedIfNull(final Object result) {
    return result == null ? REJECTED : result;
  }

  /// Both sources must give the reference, a result found without the parser.
  private static void checkReference(final String op,
                                     final String bare,
                                     final Object reference,
                                     final Object bytes,
                                     final Object chars) {
    if (!Objects.equals(reference, bytes) || !Objects.equals(reference, chars)) {
      throw new IllegalStateException(String.format("%s of '%s' gives %s from bytes and %s from chars, expected %s",
          op, bare, bytes, chars, reference));
    }
  }

  /// readBigDecimalDropZeroes against readBigDecimal from the same source: the
  /// same rejection or null, otherwise the same value at no larger a scale.
  private static void checkDropped(final String source, final Object dropped, final Object read) {
    if ((dropped == REJECTED) != (read == REJECTED) || (dropped == null) != (read == null)
        || (read instanceof BigDecimal value
        && (((BigDecimal) dropped).compareTo(value) != 0 || ((BigDecimal) dropped).scale() > value.scale()))) {
      throw new IllegalStateException(source + ": readBigDecimalDropZeroes gives " + dropped
          + " where readBigDecimal gives " + read);
    }
  }

  /// The value without the zeros at the end of its fraction, worked out on the
  /// plain text rather than the way the reader does it. Only used without an
  /// exponent, where the scale is the number of fraction digits, at most maxLen.
  private static BigDecimal withoutFractionZeros(final BigDecimal value) {
    if (value.scale() <= 0) {
      return value;
    }
    final String plain = value.toPlainString();
    int end = plain.length();
    while (plain.charAt(end - 1) == '0') {
      --end;
    }
    if (plain.charAt(end - 1) == '.') {
      --end;
    }
    return new BigDecimal(plain.substring(0, end));
  }

  /// The number at the start of the input, found without asking the parser under
  /// test: after JSON whitespace, the longest run that [#JSON_NUMBER] allows,
  /// which must end the input or be followed by whitespace, `,`, `]` or
  /// `}`. Null otherwise. The reader reads one value and stops there.
  private static String bareNumber(final byte[] data) {
    int from = 0;
    while (from < data.length && isJsonWhitespace(data[from])) {
      ++from;
    }
    final String text = new String(data, from, data.length - from, StandardCharsets.ISO_8859_1);
    final var matcher = JSON_NUMBER.matcher(text);
    if (!matcher.lookingAt()) {
      return null;
    }
    final int end = matcher.end();
    if (end < text.length()) {
      final char next = text.charAt(end);
      if (!isJsonWhitespace((byte) next) && next != ',' && next != ']' && next != '}') {
        return null;
      }
    }
    return text.substring(0, end);
  }

  private static boolean isJsonWhitespace(final byte b) {
    return b == ' ' || b == '\t' || b == '\n' || b == '\r';
  }

  /// JSON's number grammar, plus the trailing decimal point the readers accept.
  private static final Pattern JSON_NUMBER = Pattern.compile("-?(0|[1-9][0-9]*)(\\.[0-9]*)?([eE][+-]?[0-9]+)?");

  private static boolean smallExponent(final String token) {
    final int e = Math.max(token.indexOf('e'), token.indexOf('E'));
    if (e < 0) {
      return true;
    }
    final String digits = token.substring(token.charAt(e + 1) == '+' || token.charAt(e + 1) == '-' ? e + 2 : e + 1)
        .replaceFirst("^0+(?=.)", "");
    return digits.length() <= 3 || (digits.length() == 4 && digits.compareTo("1000") <= 0);
  }

  private static BigDecimal bigDecimalOrNull(final String token) {
    try {
      return new BigDecimal(token);
    } catch (final NumberFormatException notComparable) {
      return null;
    }
  }

  /// null when the scaled value does not fit in a long, or is inexact under UNNECESSARY.
  private static Long unscaledReference(final BigDecimal value, final int scale, final RoundingMode mode) {
    try {
      return value.movePointRight(scale).setScale(0, mode).longValueExact();
    } catch (final ArithmeticException rejected) {
      return null;
    }
  }

  /// null when either reader rejected; both-null means both readers rejected,
  /// which checkAgreement accepts as agreement.
  private static void checkAgreement(final String op, final Object bytes, final Object chars, final boolean ascii) {
    if (bytes != null && chars != null) {
      if (!Objects.equals(bytes, chars)) {
        throw new IllegalStateException(op + " sources disagree: bytes " + bytes + " vs chars " + chars);
      }
    } else if (ascii && (bytes != null || chars != null)) {
      throw new IllegalStateException(op + " sources disagree on rejecting an ASCII input: bytes "
          + (bytes == null ? "rejected" : bytes) + ", chars " + (chars == null ? "rejected" : chars));
    }
  }

  /// The raw unquoted token, or null when the value is not a bare number.
  private static String numberToken(final byte[] data) {
    try {
      final var ji = JsonIterator.parse(data);
      return ji.whatIsNext() == ValueType.NUMBER ? ji.readNumberAsString() : null;
    } catch (final JsonException e) {
      return null;
    }
  }

  private static boolean isPureInteger(final String token) {
    final int from = token.startsWith("-") ? 1 : 0;
    if (from == token.length()) {
      return false;
    }
    for (int i = from; i < token.length(); i++) {
      final char c = token.charAt(i);
      if (c < '0' || c > '9') {
        return false;
      }
    }
    // a leading zero is JSON-invalid: the readers reject 01, which the JDK
    // reads as 1
    return token.charAt(from) != '0' || token.length() - from == 1;
  }

  private static boolean allAscii(final byte[] data) {
    for (final byte b : data) {
      if (b < 0) {
        return false;
      }
    }
    return true;
  }
}
