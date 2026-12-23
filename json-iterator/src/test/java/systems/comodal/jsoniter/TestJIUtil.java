package systems.comodal.jsoniter;

import org.junit.jupiter.api.Test;

import java.util.HexFormat;

import static org.junit.jupiter.api.Assertions.*;
import static org.junit.jupiter.api.Assumptions.abort;

final class TestJIUtil {

  @Test
  void testEscapeJson() {
    final var clean = "hello world";
    assertSame(clean, JIUtil.escapeJson(clean));
    assertSame("", JIUtil.escapeJson(""));
    // documented contract: null is the caller's problem, not silently defaulted
    assertThrows(NullPointerException.class, () -> JIUtil.escapeJson(null));

    assertEquals("say \\\"hi\\\"", JIUtil.escapeJson("say \"hi\""));
    assertEquals("a\\\\b", JIUtil.escapeJson("a\\b"));
    // raw text: an existing backslash-quote pair is two characters to escape,
    // not an escape sequence to preserve
    assertEquals("a\\\\\\\"b", JIUtil.escapeJson("a\\\"b"));
    assertEquals("trailing\\\\", JIUtil.escapeJson("trailing\\"));

    assertEquals("line\\nbreak", JIUtil.escapeJson("line\nbreak"));
    assertEquals("\\r\\t\\b\\f", JIUtil.escapeJson("\r\t\b\f"));
    assertEquals("nul\\u0000byte", JIUtil.escapeJson("nul\0byte"));
    assertEquals("esc\\u001b", JIUtil.escapeJson("esc\033"));
    // 0x20 is the escape boundary: the last control character is escaped, a
    // space is not (input written octal: a unicode escape would be processed by
    // javac before lexing, comments included)
    assertEquals("\\u001f !", JIUtil.escapeJson("\037 !"));

    // parses back to the original raw value
    final var raw = "q\" b\\ n\n u\001 end";
    final var json = "{\"v\":\"" + JIUtil.escapeJson(raw) + "\"}";
    final var ji = JsonIterator.parse(json);
    ji.skipUntil("v");
    assertEquals(raw, ji.readString());
  }

  /// Escapes one character at a time, as the contract describes, so the sweeps
  /// below don't depend on how `escapeJson` does it.
  private static String reference(final String raw) {
    final var escaped = new StringBuilder();
    for (final char c : raw.toCharArray()) {
      switch (c) {
        case '"' -> escaped.append("\\\"");
        case '\\' -> escaped.append("\\\\");
        case '\n' -> escaped.append("\\n");
        case '\r' -> escaped.append("\\r");
        case '\t' -> escaped.append("\\t");
        case '\b' -> escaped.append("\\b");
        case '\f' -> escaped.append("\\f");
        default -> {
          if (c < 0x20) {
            escaped.append("\\u00").append(HexFormat.of().toHexDigits((byte) c));
          } else {
            escaped.append(c);
          }
        }
      }
    }
    return escaped.toString();
  }

  private static void assertMatchesReference(final String raw) {
    final var expected = reference(raw);
    final var escaped = JIUtil.escapeJson(raw);
    assertEquals(expected, escaped);
    if (expected.length() == raw.length()) {
      assertSame(raw, escaped);
    }
  }

  @Test
  void testEscapeJsonOfEveryCharacterInEveryLane() {
    // Text is tested four characters at a time, counting from the start of the
    // string. The quote comes after the word so that the word still has to move:
    // once nothing is left to escape, the rest of the text stays where it is
    for (int c = 0; c <= Character.MAX_VALUE; ++c) {
      for (int lane = 0; lane < 4; ++lane) {
        final char[] raw = "wxyz\"".toCharArray();
        raw[lane] = (char) c;
        assertMatchesReference(new String(raw));
      }
    }
  }

  /// Values on either side of each escaped range, and values that look like an
  /// escaped character in one byte or without the top bit.
  private static final char[] NEAR_ESCAPES = {
      0x00, 0x01, 0x1F, 0x20, 0x21, 0x22, 0x23, 0x5B, 0x5C, 0x5D, 0x7F, 0x80, 0xA2, 0xDC, 0xFF,
      0x100, 0x122, 0x15C, 0x2200, 0x5C00, 0x7FFF, 0x8000, 0x8022, 0x805C, 0xFFFF
  };

  @Test
  void testEscapeJsonOfNeighbouringLanes() {
    // the four lanes share one long, so a carry or borrow out of one of them
    // would change the result for the next
    for (final char first : NEAR_ESCAPES) {
      for (final char second : NEAR_ESCAPES) {
        for (final char third : NEAR_ESCAPES) {
          for (int before = 0; before < 4; ++before) {
            assertMatchesReference("wxy".substring(0, before) + first + second + third + "lmnop\"");
          }
        }
      }
    }
  }

  @Test
  void testEscapeJsonOfEveryShortMixture() {
    // Both escape widths, a control character of each, and a surrogate pair that
    // is one code point but two chars. The result is sized before anything is
    // written, and a wrong size gives the wrong text or throws
    final String[] raw = {"a", "\"", "\n", "\001", "\uD83D\uDE00"};
    final String[] escaped = {"a", "\\\"", "\\n", "\\u0001", "\uD83D\uDE00"};
    int mixtures = 1;
    for (int symbols = 1; symbols <= 7; ++symbols) {
      mixtures *= raw.length;
      for (int mixture = 0; mixture < mixtures; ++mixture) {
        final var input = new StringBuilder();
        final var expected = new StringBuilder();
        int rest = mixture;
        for (int s = 0; s < symbols; ++s) {
          input.append(raw[rest % raw.length]);
          expected.append(escaped[rest % raw.length]);
          rest /= raw.length;
        }
        assertEquals(expected.toString(), JIUtil.escapeJson(input.toString()));
      }
    }
  }

  @Test
  void testEscapeJsonKeepsTheTextAroundEscapes() {
    // The result is built over the input, in the same buffer. The text varies,
    // because in a run of one letter a character that moved to the wrong place,
    // or was overwritten by its neighbour, looks right. Some cuts in the second
    // text also split a surrogate pair
    final String[] texts = {
        "abcdefghijklmnopqrstuvwxyzABCDEFGHIJKLMNOPQRSTUVWXYZ",
        "é中\uD83D\uDE00ß日a\uD83D\uDE01本büñ語\uD83D\uDE02cдж\uD83D\uDE03ефdгикл\uD83D\uDE04мнопрстe\uD83D\uDE05уфхцчшщъ"
    };
    final String[] escapes = {"\"", "\001", "\n", "\"\001", "\001\"", "\\\"\n\001\037", "\001".repeat(9)};
    for (final var text : texts) {
      for (final var escape : escapes) {
        for (int before = 0; before <= 9; ++before) {
          for (int between = 0; between <= 9; ++between) {
            for (int after = 0; after <= 17; ++after) {
              final int second = before + between;
              assertMatchesReference(text.substring(0, before) + escape
                  + text.substring(before, second) + escape
                  + text.substring(second, second + after));
            }
          }
        }
      }
    }
  }

  @Test
  void testEscapeJsonOfTextTooLongToEscape() {
    // the fewest control characters whose escapes pass Integer.MAX_VALUE; as an
    // int the length of the result would be negative. Not every collector can fit
    // the 358 MB string in the default 512 MB test heap, and JUnit stops the whole
    // run if a test throws an OutOfMemoryError
    final String raw;
    try {
      raw = "\001".repeat(357_913_942);
    } catch (final OutOfMemoryError e) {
      abort("this JVM can't allocate the 358 MB string: " + e.getMessage());
      return;
    }
    final var error = assertThrows(OutOfMemoryError.class, () -> JIUtil.escapeJson(raw));
    // running out of heap is the same type of error
    assertEquals("Escaped JSON string is too long: 2147483652 characters", error.getMessage());
  }

  @Test
  void testEscapeJsonRoundTripsEveryAsciiAtEveryPosition() {
    // property: whatever escapeJson emits parses back to exactly the input
    for (int c = 0; c <= 0x7F; ++c) {
      final char ch = (char) c;
      for (final var raw : new String[]{
          String.valueOf(ch),
          "a" + ch,
          ch + "a",
          "a" + ch + "b",
          '"' + String.valueOf(ch) + '"',
          "ab" + ch + "cd" + ch + "ef"
      }) {
        final var ji = JsonIterator.parse("{\"v\":\"" + JIUtil.escapeJson(raw) + "\"}");
        ji.skipUntil("v");
        assertEquals(raw, ji.readString(), () -> "round trip failed for 0x" + Integer.toHexString(ch));
      }
    }
  }

  /// The characters worth walking: both escape-set boundaries (0x1F/0x20 and
  /// the quote/backslash), every short-escape form, and representatives of the
  /// pass-through classes.
  private static final char[] SWEEP_CHARS = {
      '"', '\\', '\n', '\r', '\t', '\b', '\f',
      (char) 0x00, (char) 0x01, (char) 0x1F, (char) 0x20, (char) 0x21, (char) 0x5B, (char) 0x5D,
      (char) 0x7F, 'a', 'é', '中'
  };

  @Test
  void testEscapeJsonEscapesEachCharacterIndependentlyOfPosition() {
    // Property, not a restatement: escaping is per-character, so a character's
    // escape is whatever escapeJson produces for it alone, and placing it at any
    // offset must yield prefix + that + suffix. Deriving the expectation from the
    // method itself means this test cannot drift from the escape table.
    final int window = 40;
    for (final char c : SWEEP_CHARS) {
      final var escape = JIUtil.escapeJson(String.valueOf(c));
      for (int i = 0; i < window; ++i) {
        final var head = "a".repeat(i);
        final var tail = "a".repeat(window - 1 - i);
        final int offset = i;
        assertEquals(head + escape + tail, JIUtil.escapeJson(head + c + tail),
            () -> "offset " + offset + " of 0x" + Integer.toHexString(c)
        );
      }
    }
  }

  @Test
  void testEscapeJsonHandlesTwoEscapesAtEveryOffsetPair() {
    // Walking both offsets over a window covers adjacent escapes, escapes at the
    // very start and end, and every gap in between.
    final int window = 16;
    for (final char first : new char[]{'"', '\\', (char) 0x01}) {
      for (final char second : new char[]{'\n', (char) 0x1F}) {
        final var firstEscape = JIUtil.escapeJson(String.valueOf(first));
        final var secondEscape = JIUtil.escapeJson(String.valueOf(second));
        for (int i = 0; i < window; ++i) {
          for (int j = i + 1; j < window; ++j) {
            final var raw = "b".repeat(i) + first + "b".repeat(j - i - 1) + second
                + "b".repeat(window - j - 1);
            final var want = "b".repeat(i) + firstEscape + "b".repeat(j - i - 1) + secondEscape
                + "b".repeat(window - j - 1);
            final int a = i;
            final int b = j;
            assertEquals(want, JIUtil.escapeJson(raw), () -> "escapes at " + a + " and " + b);
          }
        }
      }
    }
  }

  @Test
  void testEscapeJsonPassesNonAsciiThroughUntouched() {
    // Only 0x00-0x1F, '"' and '\\' are escaped; everything above stays raw, so
    // non-ASCII costs no allocation at all
    for (final var raw : new String[]{"aéb", "a中b", "a😀b", "ab", "é中"}) {
      assertSame(raw, JIUtil.escapeJson(raw), () -> "should pass through: " + raw);
    }

    // A surrogate pair is two chars to this method and neither is in the escape
    // set, so the pair survives intact through an embed-and-parse round trip
    final var emoji = "a😀b";
    final var ji = JsonIterator.parse("{\"v\":\"" + JIUtil.escapeJson(emoji) + "\"}");
    ji.skipUntil("v");
    assertEquals(emoji, ji.readString());

    // Lone surrogates are passed through verbatim: this method escapes, it does
    // not validate UTF-16 pairing, and whether an unpaired surrogate survives is
    // decided by however the caller encodes the result (a UTF-8 encode replaces
    // it). Pinned so a change here is a deliberate one
    assertSame("a\uD83Db", JIUtil.escapeJson("a\uD83Db"));
    assertSame("a\uDE00b", JIUtil.escapeJson("a\uDE00b"));
  }

  @Test
  void testEscapeJsonAllocatesOnlyWhenEscaping() {
    // the same-instance contract is half the story; the complement is that a
    // string needing an escape must come back as a different instance
    assertSame("clean", JIUtil.escapeJson("clean"));
    assertNotSame("a\"b", JIUtil.escapeJson("a\"b"));
    assertNotSame("a\\b", JIUtil.escapeJson("a\\b"));
    assertNotSame("a\nb", JIUtil.escapeJson("a\nb"));
  }

  @Test
  void testEscapeJsonTreatsItsOwnOutputAsRawText() {
    // escapeJson is not idempotent, by design: it escapes raw text rather than
    // preserving existing escape sequences, so escaping twice doubles them.
    // Callers escape once
    final var once = JIUtil.escapeJson("a\"b");
    assertEquals("a\\\"b", once);
    assertEquals("a\\\\\\\"b", JIUtil.escapeJson(once));
  }

  @Test
  void testEscapeQuotes() {
    final var escaped = """
        {\\"hello\\": \\"world\\"}""";

    var nestedJson = """
        {"hello": "world"}""";
    assertEquals(escaped, JIUtil.escapeQuotes(nestedJson));
    assertEquals(escaped, JIUtil.escapeQuotesChecked(nestedJson));

    nestedJson = """
        {"hello": "\\"world\\""}""";
    assertEquals("""
        {\\"hello\\": \\"\\"world\\"\\"}""", JIUtil.escapeQuotes(nestedJson)
    );
    assertEquals("""
        {\\"hello\\": \\"\\"world\\"\\"}""", JIUtil.escapeQuotesChecked(nestedJson)
    );

    assertSame(escaped, JIUtil.escapeQuotes(escaped));
    assertSame(escaped, JIUtil.escapeQuotesChecked(escaped));
  }

  @Test
  void testEscapeQuotesRemoveNewLines() {
    assertSame("", JIUtil.escapeQuotesRemoveNewLines(""));
    assertSame("", JIUtil.escapeQuotesRemoveNewLinesChecked(""));
    assertSame("", JIUtil.escapeQuotes(""));
    assertSame("", JIUtil.escapeQuotesChecked(""));

    var json = "{\"hello\":\n \"world\"\r}";
    var expected = "{\\\"hello\\\": \\\"world\\\"}";
    assertEquals(expected, JIUtil.escapeQuotesRemoveNewLines(json));
    assertEquals(expected, JIUtil.escapeQuotesRemoveNewLinesChecked(json));

    json = "{\"hello\": \"world\"}";
    expected = "{\\\"hello\\\": \\\"world\\\"}";
    assertEquals(expected, JIUtil.escapeQuotesRemoveNewLines(json));
    assertEquals(expected, JIUtil.escapeQuotesRemoveNewLinesChecked(json));

    json = "{\n\"hello\": \"world\"}";
    assertEquals(expected, JIUtil.escapeQuotesRemoveNewLines(json));
    assertEquals(expected, JIUtil.escapeQuotesRemoveNewLinesChecked(json));

    json = "hello\nworld\r\n";
    expected = "helloworld";
    assertEquals(expected, JIUtil.escapeQuotesRemoveNewLines(json));
    assertEquals(expected, JIUtil.escapeQuotesRemoveNewLinesChecked(json));

    json = "no special characters";
    assertSame(json, JIUtil.escapeQuotesRemoveNewLines(json));
    assertSame(json, JIUtil.escapeQuotesRemoveNewLinesChecked(json));

    json = "\"escaped \\\" quote\" \n \r";
    expected = "\\\"escaped \\\" quote\\\"  ";
    assertEquals(expected, JIUtil.escapeQuotesRemoveNewLines(json));
    assertEquals(expected, JIUtil.escapeQuotesRemoveNewLinesChecked(json));

    json = "\n\"newline before quote\"";
    expected = "\\\"newline before quote\\\"";
    assertEquals(expected, JIUtil.escapeQuotesRemoveNewLines(json));
    assertEquals(expected, JIUtil.escapeQuotesRemoveNewLinesChecked(json));

    json = "  \r  \n  \"spaces and newlines before quote\"";
    expected = "      \\\"spaces and newlines before quote\\\"";
    assertEquals(expected, JIUtil.escapeQuotesRemoveNewLines(json));
    assertEquals(expected, JIUtil.escapeQuotesRemoveNewLinesChecked(json));
  }

  @Test
  void testRemovedLineBreakKeepsTheBackslashesBeforeIt() {
    // Regression: when the first special character was a line break, the checked
    // variant forgot the backslash before it and escaped the quote after it again,
    // which left an unescaped quote in the output.
    for (final var lineBreak : new String[]{"\n", "\r", "\r\n"}) {
      final var escapedQuote = "say \\" + lineBreak + "\"hi";
      assertEquals("say \\\"hi", JIUtil.escapeQuotesRemoveNewLines(escapedQuote));
      assertEquals("say \\\"hi", JIUtil.escapeQuotesRemoveNewLinesChecked(escapedQuote));
      // an even run escapes itself, so the quote still needs a backslash
      final var bareQuote = "say \\\\" + lineBreak + "\"hi";
      assertEquals("say \\\\\\\"hi", JIUtil.escapeQuotesRemoveNewLines(bareQuote));
      assertEquals("say \\\\\\\"hi", JIUtil.escapeQuotesRemoveNewLinesChecked(bareQuote));
    }
  }

  /// Escapes each quote that an even run of backslashes precedes.
  private static String referenceEscapeQuotes(final String str) {
    final var escaped = new StringBuilder();
    int backslashes = 0;
    for (int i = 0; i < str.length(); ++i) {
      final char c = str.charAt(i);
      if (c == '"' && backslashes % 2 == 0) {
        escaped.append('\\');
      }
      escaped.append(c);
      backslashes = c == '\\' ? backslashes + 1 : 0;
    }
    return escaped.toString();
  }

  /// The same instance comes back when there is nothing to change.
  private static void assertEscaped(final String str, final String expected, final String actual) {
    if (expected.equals(str)) {
      assertSame(str, actual, str);
    } else {
      assertEquals(expected, actual, str);
    }
  }

  @Test
  void testEscapeQuotesMatchesTheReferenceOnEveryShortString() {
    final char[] alphabet = {'\\', '"', '\n', '\r', 'a'};
    int strings = 1;
    for (int length = 0; length <= 6; ++length, strings *= alphabet.length) {
      final char[] chars = new char[length];
      for (int n = 0; n < strings; ++n) {
        for (int i = 0, rest = n; i < length; ++i, rest /= alphabet.length) {
          chars[i] = alphabet[rest % alphabet.length];
        }
        final var str = new String(chars);
        final var escaped = referenceEscapeQuotes(str);
        assertEscaped(str, escaped, JIUtil.escapeQuotes(str));
        assertEscaped(str, escaped, JIUtil.escapeQuotesChecked(str));
        final var oneLine = referenceEscapeQuotes(str.replace("\n", "").replace("\r", ""));
        assertEscaped(str, oneLine, JIUtil.escapeQuotesRemoveNewLines(str));
        assertEscaped(str, oneLine, JIUtil.escapeQuotesRemoveNewLinesChecked(str));
      }
    }
  }

  @Test
  void testEscapeQuotesCheckedLeadingQuote() {
    // A quote at index 0 takes the dedicated firstUnescapedQuote == 0 branch.
    assertEquals("\\\"abc\\\"def", JIUtil.escapeQuotesChecked("\"abc\"def"));
    assertEquals("\\\"abc\\\"def", JIUtil.escapeQuotes("\"abc\"def"));
  }

  @Test
  void testEscapeQuotesLeadingQuoteOnlySpecial() {
    // Regression: when the ONLY quote sits at index 0, the end-of-scan
    // "nothing changed" check used to conflate with the flushed leading
    // escape and returned the input unescaped.
    assertEquals("\\\"abc", JIUtil.escapeQuotesChecked("\"abc"));
    assertEquals("\\\"abc", JIUtil.escapeQuotes("\"abc"));
    assertEquals("\\\"", JIUtil.escapeQuotes("\""));
    assertEquals("\\\"", JIUtil.escapeQuotesChecked("\""));
    assertEquals("\\\"abc", JIUtil.escapeQuotesRemoveNewLinesChecked("\"abc"));
    assertEquals("\\\"", JIUtil.escapeQuotesRemoveNewLines("\""));
  }

  @Test
  void testEscapeQuotesCheckedEscapedQuotes() {
    // A lone escaped quote is a no-op: the checked scan must return the same
    // instance, including when the backslash run starts at index 0 and when
    // the escaped quote is the final character.
    final var escapedOnly = "\\\"";
    assertSame(escapedOnly, JIUtil.escapeQuotesChecked(escapedOnly));
    final var escapedTail = "ab\\\"";
    assertSame(escapedTail, JIUtil.escapeQuotesChecked(escapedTail));
    // The public variant treats an already-escaped quote the same way.
    final var escapedMid = "a\\\"b";
    assertSame(escapedMid, JIUtil.escapeQuotes(escapedMid));

    // An escaped quote (backslash at index 0) followed by an unescaped quote:
    // only the unescaped one gains a backslash.
    assertEquals("\\\"a\\\"b", JIUtil.escapeQuotesChecked("\\\"a\"b"));
    assertEquals("a\\\"b\\\"c", JIUtil.escapeQuotesChecked("a\\\"b\"c"));
  }

  @Test
  void testEscapeQuotesCheckedBackslashRunBeforeQuote() {
    // The checked scan counts the whole backslash run, not just the adjacent
    // char: an even run means the quote itself is unescaped and must gain a
    // backslash, an odd run means it is already escaped and the input comes
    // back as the same instance.
    assertEquals("a\\\\\\\"", JIUtil.escapeQuotesChecked("a\\\\\""));
    final var oddRun = "a\\\\\\\"";
    assertSame(oddRun, JIUtil.escapeQuotesChecked(oddRun));
    // A run reaching index 0 exercises the count's lower bound.
    assertEquals("\\\\\\\"", JIUtil.escapeQuotesChecked("\\\\\""));
    final var oddRunAtStart = "\\\\\\\"";
    assertSame(oddRunAtStart, JIUtil.escapeQuotesChecked(oddRunAtStart));
  }

  @Test
  void testEscapeQuotesRemoveNewLinesCheckedBackslashRunBeforeQuote() {
    // Same run-parity contract as escapeQuotesChecked, through the variant
    // with its own copy of the counting scan.
    assertEquals("a\\\\\\\"", JIUtil.escapeQuotesRemoveNewLinesChecked("a\\\\\""));
    final var oddRun = "a\\\\\\\"";
    assertSame(oddRun, JIUtil.escapeQuotesRemoveNewLinesChecked(oddRun));
    assertEquals("\\\\\\\"", JIUtil.escapeQuotesRemoveNewLinesChecked("\\\\\""));
    final var oddRunAtStart = "\\\\\\\"";
    assertSame(oddRunAtStart, JIUtil.escapeQuotesRemoveNewLinesChecked(oddRunAtStart));
    final var escapedAtStart = "\\\"";
    assertSame(escapedAtStart, JIUtil.escapeQuotesRemoveNewLinesChecked(escapedAtStart));
    assertEquals(escapedAtStart, JIUtil.escapeQuotesRemoveNewLinesChecked(escapedAtStart + '\n'));
    // A single escaped quote scans past; a later newline still routes to the
    // strip with everything before it preserved verbatim.
    final var escapedOnly = "a\\\"";
    assertSame(escapedOnly, JIUtil.escapeQuotesRemoveNewLinesChecked(escapedOnly));
    assertEquals("a\\\"b", JIUtil.escapeQuotesRemoveNewLinesChecked("a\\\"b\n"));
  }

  @Test
  void testEscapeQuotesRemoveNewLinesLeadingNewlineOnly() {
    // A leading newline stripped with nothing escaped is the one shape where
    // the scan ends having emitted nothing yet must NOT return the input
    // unchanged.
    assertEquals("abc", JIUtil.escapeQuotesRemoveNewLines("\nabc"));
    assertEquals("abc", JIUtil.escapeQuotesRemoveNewLines("\rabc"));
    assertEquals("abc", JIUtil.escapeQuotesRemoveNewLinesChecked("\nabc"));
    assertEquals("", JIUtil.escapeQuotesRemoveNewLines("\n\r"));
  }

  @Test
  void testEscapeQuotesRemoveNewLinesCheckedQuoteBeforeBackslash() {
    // First special char is an unescaped quote whose *following* char is a
    // backslash: the escape check must look backwards, not forwards.
    assertEquals("a\\\"\\x", JIUtil.escapeQuotesRemoveNewLinesChecked("a\"\\x"));
    assertEquals("a\\\"\\x", JIUtil.escapeQuotesRemoveNewLines("a\"\\x"));
  }

  @Test
  void testFieldHashCode() {
    // 31-based ascii hash over the [from, to) window; chars above 0xff are
    // masked to their low byte.
    final char[] value = {'a', 'é', 'z', 'q'};
    assertEquals(31 * (31 * 'a' + 0xe9) + 'z', JIUtil.fieldHashCode(value, 0, 3));
    assertEquals(31 * 0xe9 + 'z', JIUtil.fieldHashCode(value, 1, 3));
    assertEquals(0, JIUtil.fieldHashCode(value, 2, 2));
    assertEquals(0x100 & 0xff, JIUtil.fieldHashCode(new char[]{'Ā', 'x'}, 0, 1));
  }

  @Test
  void testFieldCompare() {
    assertEquals(0, JIUtil.fieldCompare("ab", new char[]{'a', 'b', 'x'}, 0, 2));
    assertEquals(0, JIUtil.fieldCompare("bc", new char[]{'a', 'b', 'c', 'x'}, 1, 2));
    // Length mismatches short-circuit to len - field.length().
    assertEquals(-1, JIUtil.fieldCompare("abc", new char[]{'a', 'b', 'x'}, 0, 2));
    assertEquals(1, JIUtil.fieldCompare("ab", new char[]{'a', 'b', 'c', 'x'}, 0, 3));
    assertEquals(-3, JIUtil.fieldCompare("abcd", new char[]{'a'}, 0, 1));
    // Equal lengths compare positionally, returning the first difference.
    assertEquals(Character.compare('b', 'a'), JIUtil.fieldCompare("ab", new char[]{'b', 'b', 'q'}, 0, 2));
    assertEquals(Character.compare('x', 'y'), JIUtil.fieldCompare("ay", new char[]{'a', 'x', 'q'}, 0, 2));
  }

  @Test
  void testCompileReplacePattern() {
    assertEquals(0x2222222222222222L, JIUtil.compileReplacePattern((byte) '"'));
    assertEquals(0x5C5C5C5C5C5C5C5CL, JIUtil.compileReplacePattern((byte) '\\'));
    // A byte with the sign bit set must not sign-extend across the pattern.
    assertEquals(0xABABABABABABABABL, JIUtil.compileReplacePattern((byte) 0xAB));
    assertEquals(0L, JIUtil.compileReplacePattern((byte) 0));
    assertEquals(-1L, JIUtil.compileReplacePattern((byte) 0xFF));
  }
}
