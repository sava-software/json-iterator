package systems.comodal.jsoniter;

import java.nio.ByteBuffer;
import java.nio.charset.CharacterCodingException;
import java.nio.charset.CodingErrorAction;
import java.time.DateTimeException;
import java.time.Instant;
import java.time.format.DateTimeFormatter;
import java.time.format.DateTimeParseException;
import java.util.Objects;
import java.util.function.Supplier;

import static java.nio.charset.StandardCharsets.UTF_8;

/// Jazzer entry point exercising `readInstant` against the JDK's parsers, and
/// `readDateTime` — InstantParser consumes the
/// string's chars arithmetically, so this is a robustness net: any input must
/// either parse, or reject with [JsonException] or [DateTimeException] (the
/// documented contract); anything else — a bounds fault from a short or
/// malformed timestamp, an unchecked arithmetic error — is a finding. Both
/// sources must agree on the parsed instant.
///
/// Deliberately has no Jazzer imports so it compiles with the regular test sources;
/// the raw `byte[]` signature is all the driver needs.
///
/// Run with `./gradlew :json-iterator:fuzzInstant [-PmaxFuzzTime=<seconds>]`.
public final class InstantFuzz {

  public static void fuzzerTestOneInput(final byte[] data) {
    requireStrictMatchesJdk(() -> JsonIterator.parse(data));
    Instant bytesValue = null;
    boolean bytesRejected = false;
    try {
      bytesValue = JsonIterator.parse(data).readDateTime();
    } catch (final JsonException | DateTimeException expected) {
      bytesRejected = true;
    }

    final char[] chars = decodeStrict(data);
    if (chars == null) {
      return;
    }
    requireStrictMatchesJdk(() -> JsonIterator.parse(chars));
    Instant charsValue = null;
    boolean charsRejected = false;
    try {
      charsValue = JsonIterator.parse(chars).readDateTime();
    } catch (final JsonException | DateTimeException expected) {
      charsRejected = true;
    }

    if (bytesRejected != charsRejected) {
      throw new IllegalStateException("sources disagree on rejection: bytes "
          + (bytesRejected ? "rejected" : bytesValue) + ", chars "
          + (charsRejected ? "rejected" : charsValue));
    }
    if (!bytesRejected && !Objects.equals(bytesValue, charsValue)) {
      throw new IllegalStateException("sources disagree: bytes " + bytesValue + " vs chars " + charsValue);
    }
  }

  /// Unchecked here: the JDK gets the text from `readString`, so a decoding fault that
  /// `readInstant` shares with it goes unseen. `fuzzJson` and the string tests cover decoding.
  private static void requireStrictMatchesJdk(final Supplier<JsonIterator> source) {
    String text = null;
    boolean readable = true;
    try {
      text = source.get().readString();
    } catch (final JsonException expected) {
      readable = false;
    }
    final var expected = text == null ? null : jdkInstant(text);
    final Instant instant;
    try {
      instant = source.get().readInstant();
    } catch (final JsonException e) {
      if (readable) {
        throw new IllegalStateException("readInstant rejects a readable string: " + text, e);
      }
      return;
    } catch (final DateTimeParseException e) {
      if (text == null || expected != null) {
        throw new IllegalStateException("readInstant rejects " + text + ", the JDK reads " + expected, e);
      }
      return;
    }
    if (!readable || (text != null && expected == null) || !Objects.equals(expected, instant)) {
      throw new IllegalStateException("readInstant reads " + text + " as " + instant + ", the JDK as " + expected);
    }
  }

  /// What the JDK reads, or null if neither of its parsers accepts the text. Both are asked, so
  /// that this does not share the library's way of choosing one.
  static Instant jdkInstant(final String text) {
    Instant iso = null;
    try {
      iso = Instant.parse(text);
    } catch (final DateTimeException expected) {
      // not an ISO instant
    }
    try {
      final var rfc1123 = DateTimeFormatter.RFC_1123_DATE_TIME.parse(text, Instant::from);
      if (iso != null) {
        throw new IllegalStateException("both JDK parsers accept " + text);
      }
      return rfc1123;
    } catch (final DateTimeException expected) {
      return iso;
    }
  }

  private static char[] decodeStrict(final byte[] data) {
    final var decoder = UTF_8.newDecoder()
        .onMalformedInput(CodingErrorAction.REPORT)
        .onUnmappableCharacter(CodingErrorAction.REPORT);
    try {
      final var decoded = decoder.decode(ByteBuffer.wrap(data));
      final char[] chars = new char[decoded.remaining()];
      decoded.get(chars);
      return chars;
    } catch (final CharacterCodingException e) {
      return null;
    }
  }
}
