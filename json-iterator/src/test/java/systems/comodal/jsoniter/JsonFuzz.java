package systems.comodal.jsoniter;

import java.nio.ByteBuffer;
import java.nio.charset.CharacterCodingException;
import java.nio.charset.CodingErrorAction;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;

import static java.nio.charset.StandardCharsets.UTF_8;

/// Jazzer entry point exercising the byte and char sourced iterators differentially:
/// the same document walked through `BytesJsonIterator` (the raw UTF-8 bytes) and
/// `CharsJsonIterator` (the strict UTF-8 decoding of those bytes) must produce the
/// same event stream, or both must reject the document.
///
/// [JsonException] is the only accepted rejection on either path — any other
/// throwable is a finding.
///
/// Inputs that are not well-formed UTF-8 cannot be compared — the char source
/// never sees them — so they are held to RFC 8259 §8.1 instead: JSON text is
/// UTF-8, therefore the byte source must reject them. That binds only what the
/// parser actually consumed and decoded: the walk reads one value and stops, so
/// bytes after it are never examined, which is the pull-parser contract.
///
/// `skip()` scans strings with code of its own on each source, so the same document
/// is also skipped whole on both. It is not compared with the walk: a skip checks a
/// number's characters, not its grammar.
///
/// Deliberately has no Jazzer imports so it compiles with the regular test sources;
/// the raw `byte[]` signature is all the driver needs.
///
/// Run with `./gradlew :json-iterator:fuzzJson [-PmaxFuzzTime=<seconds>]`.
public final class JsonFuzz {

  /// Values nested deeper than this are skipped, not walked: the walker recurses per
  /// level and must not overflow the harness stack. skip() itself is iterative, so
  /// the library still scans the whole subtree.
  private static final int MAX_DEPTH = 64;

  /// Every string value is additionally resolved through [JsonIterator#matchString]
  /// and [JsonIterator#matchStringOrThrow] against a linear-scan oracle over these
  /// names. Chosen to stress the length + first/last-eight-bytes hash: word-load
  /// boundaries at eight and sixteen bytes, a pair differing only in the middle,
  /// and multibyte names forcing the char-source UTF-8 fallback.
  private static final List<String> MATCH_NAMES = List.of(
      "", "a", "ab", "abcdefg", "abcdefgh", "abcdefghi",
      "abcdefghijklmnop", "abcdefghijklmnopq",
      "prefix--MIDDLE--suffix", "prefix--CENTER--suffix",
      "поле", "值",
      "?" // what String.getBytes writes for an unpaired surrogate
  );
  private static final FieldMatcher MATCHER = FieldMatcher.of(MATCH_NAMES.toArray(String[]::new));

  public static void fuzzerTestOneInput(final byte[] data) {
    final var byteEvents = new ArrayList<String>();
    final var byteIterator = JsonIterator.parse(data);
    boolean bytesRejected = false;
    try {
      walk(byteIterator, byteEvents, 0);
    } catch (final JsonException expected) {
      bytesRejected = true;
    }

    final char[] chars = decodeStrict(data);
    if (chars == null) {
      // RFC 8259 §8.1 makes JSON text UTF-8, so bytes that are not well-formed
      // UTF-8 are not a document and the byte source must reject them. That is
      // the only oracle available here — the char source cannot see this input
      // at all — and without it the whole non-UTF-8 space was a blind spot in
      // which a *silent mis-parse* left no trace: not a crash, and nothing to
      // compare against. Unvalidated continuation bytes lived there through a
      // saturated campaign, absorbing a string's own closing quote and
      // resynchronising on a later one.
      //
      // Sound only when the walk decoded everything it consumed: past MAX_DEPTH it
      // skips instead, and a skip checks a sequence's shape rather than its content.
      if (!bytesRejected
          && decodeStrict(Arrays.copyOf(data, byteIterator.mark())) == null
          && !byteEvents.contains("deep-array")
          && !byteEvents.contains("deep-object")) {
        throw new IllegalStateException(
            "accepted a value that is not well-formed UTF-8: " + summarize(byteEvents));
      }
      return;
    }
    final var charEvents = new ArrayList<String>();
    boolean charsRejected = false;
    try {
      walk(JsonIterator.parse(chars), charEvents, 0);
    } catch (final JsonException expected) {
      charsRejected = true;
    }

    if (bytesRejected != charsRejected) {
      throw new IllegalStateException("sources disagree on rejection: bytes "
          + (bytesRejected ? "rejected" : "accepted " + summarize(byteEvents))
          + ", chars "
          + (charsRejected ? "rejected" : "accepted " + summarize(charEvents)));
    }
    if (!bytesRejected && !byteEvents.equals(charEvents)) {
      throw new IllegalStateException("event streams diverge: bytes "
          + summarize(byteEvents) + " vs chars " + summarize(charEvents));
    }

    final int byteEnd = skipRoot(JsonIterator.parse(data));
    final int charEnd = skipRoot(JsonIterator.parse(chars));
    // strict, or a skip that stops inside a character would count as one char too
    final char[] skipped = decodeStrict(Arrays.copyOf(data, Math.max(byteEnd, 0)));
    if (skipped == null || (byteEnd < 0 ? -1 : skipped.length) != charEnd) {
      throw new IllegalStateException("skip diverges, -1 being a rejection: bytes stop at byte "
          + byteEnd + ", chars at char " + charEnd);
    }
  }

  /// The position after the skipped root value, or -1 when the skip rejects it.
  private static int skipRoot(final JsonIterator ji) {
    try {
      return ji.skip().mark();
    } catch (final JsonException expected) {
      return -1;
    }
  }

  private static void walk(final JsonIterator ji, final List<String> events, final int depth) {
    switch (ji.whatIsNext()) {
      case STRING -> {
        final int start = ji.mark();
        final var str = ji.readString();
        final int end = ji.mark();
        matchDifferentially(ji, str, start, end);
        events.add("str:" + str);
      }
      case NUMBER -> events.add("num:" + ji.readNumberAsString());
      case BOOLEAN -> events.add("bool:" + ji.readBoolean());
      case NULL -> {
        ji.skip();
        events.add("null");
      }
      case ARRAY -> {
        if (depth == MAX_DEPTH) {
          ji.skip();
          events.add("deep-array");
          return;
        }
        events.add("[");
        while (ji.readArray()) {
          walk(ji, events, depth + 1);
        }
        events.add("]");
      }
      case OBJECT -> {
        if (depth == MAX_DEPTH) {
          ji.skip();
          events.add("deep-object");
          return;
        }
        events.add("{");
        ji.testObject(events, (evts, buf, offset, len, j) -> {
              evts.add("field:" + new String(buf, offset, len));
              walk(j, evts, depth + 1);
              return true;
            }
        );
        events.add("}");
      }
      case INVALID -> {
        ji.skip();
        throw new IllegalStateException("skip accepted an invalid leading token");
      }
    }
  }

  /// Re-reads the string at [start, end) through both matcher entry points and
  /// checks them against the oracle: the index of the decoded string among
  /// [#MATCH_NAMES], or -1. A [JsonException] here propagates as an ordinary
  /// rejection — the byte/char comparison in the caller still applies.
  private static void matchDifferentially(final JsonIterator ji, final String str, final int start, final int end) {
    final int expected = MATCH_NAMES.indexOf(str);
    ji.reset(start);
    final int matched = ji.matchString(MATCHER);
    if (matched != expected) {
      throw new IllegalStateException("matchString resolved \"" + str + "\" to " + matched + ", expected " + expected);
    }
    ji.reset(start);
    try {
      final int index = ji.matchStringOrThrow(MATCHER);
      if (index != expected) {
        throw new IllegalStateException("matchStringOrThrow resolved \"" + str + "\" to " + index + ", expected " + expected);
      }
    } catch (final JsonException e) {
      if (expected >= 0) {
        throw new IllegalStateException("matchStringOrThrow rejected declared name \"" + str + '"', e);
      }
    }
    ji.reset(end);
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

  private static String summarize(final List<String> events) {
    final var joined = String.join(", ", events);
    return joined.length() > 512
        ? "[" + joined.substring(0, 512) + "..."
        : "[" + joined + "]";
  }
}
