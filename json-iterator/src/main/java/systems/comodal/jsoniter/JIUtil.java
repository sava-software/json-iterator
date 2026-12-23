package systems.comodal.jsoniter;

public final class JIUtil {

  private JIUtil() {
  }

  public static int fieldHashCode(final char[] value, int from, final int to) {
    int h = 0;
    while (from < to) {
      h = 31 * h + (value[from++] & 0xff);
    }
    return h;
  }

  public static int fieldCompare(final String field, final char[] buf, final int offset, final int len) {
    int i = len - field.length();
    if (i == 0) {
      for (int j = offset, c; i < len; i++, j++) {
        if ((c = Character.compare(buf[j], field.charAt(i))) != 0) {
          return c;
        }
      }
      return 0;
    } else {
      return i;
    }
  }

  public static long compileReplacePattern(final byte byteToFind) {
    final long pattern = byteToFind & 0xFFL;
    return pattern
        | (pattern << 8)
        | (pattern << 16)
        | (pattern << 24)
        | (pattern << 32)
        | (pattern << 40)
        | (pattern << 48)
        | (pattern << 56);
  }


  private static final char[] HEX_DIGITS = "0123456789abcdef".toCharArray();

  // How many characters escaping adds. Nothing above 0xFF is escaped, and
  // neither is 0xFF, so its entry stands in for all of them.
  private static final byte[] EXTRA = new byte[0x100];

  // A control character's escape: its text in the low six bytes, first
  // character lowest, and its length in the top byte.
  private static final long[] CONTROL_ESCAPES = new long[0x20];

  static {
    for (int c = 0; c < 0x20; ++c) {
      defineControl(c, '\\', 'u', '0', '0', HEX_DIGITS[c >> 4], HEX_DIGITS[c & 0xF]);
    }
    defineControl('\b', '\\', 'b');
    defineControl('\t', '\\', 't');
    defineControl('\n', '\\', 'n');
    defineControl('\f', '\\', 'f');
    defineControl('\r', '\\', 'r');
    EXTRA['"'] = 1;
    EXTRA['\\'] = 1;
  }

  private static void defineControl(final int c, final char... text) {
    long packed = (long) text.length << 56;
    for (int i = 0; i < text.length; ++i) {
      packed |= (long) text[i] << (i << 3);
    }
    CONTROL_ESCAPES[c] = packed;
    EXTRA[c] = (byte) (text.length - 1);
  }

  private static int extra(final char c) {
    return EXTRA[Math.min(c, 0xFF)];
  }

  /// Escapes a raw string for embedding inside a JSON string literal:
  /// `"` and `\` are backslash-escaped, and control characters below 0x20
  /// are emitted as their short escape (`\n`, `\r`, `\t`, `\b`, `\f`) or
  /// a four-hex-digit unicode escape. Unlike [#escapeQuotesChecked(String)], the input is treated
  /// as raw text — a backslash already followed by a quote is itself
  /// escaped rather than interpreted as an existing escape sequence.
  /// Returns the same instance when no escaping is needed.
  ///
  /// Only `"`, `\` and 0x00-0x1F are escaped. Everything else — non-ASCII,
  /// DEL, and surrogates alike — is passed through unchanged, and UTF-16
  /// pairing is not validated: a well-formed pair survives intact, and so does
  /// a lone surrogate. Whether an unpaired one reaches its destination
  /// therefore depends on how the caller encodes the result, since UTF-8
  /// cannot represent one (Java's default encoder substitutes it silently).
  /// Callers that can receive unpaired surrogates should reject or replace
  /// them upstream. Note this differs from a well-formed `JSON.stringify`,
  /// which escapes lone surrogates instead.
  ///
  /// The input must be non-null: `null` throws a `NullPointerException`.
  /// Callers with nullable inputs choose their own null representation
  /// upstream (omit the field, emit a JSON `null`, or default to `""`) —
  /// this method does not pick one for them.
  public static String escapeJson(final String str) {
    final int len = str.length();
    // No early exit at the first special character: the whole scan gives the
    // exact length of the result. AGENTS.md has the measurements.
    long extra = 0;
    int i = 0;
    for (final int end = len - 3; i < end; i += 4) {
      extra += (extra(str.charAt(i)) + extra(str.charAt(i + 1)))
          + (extra(str.charAt(i + 2)) + extra(str.charAt(i + 3)));
    }
    for (; i < len; ++i) {
      extra += extra(str.charAt(i));
    }
    if (extra == 0) {
      return str;
    }
    final long total = len + extra;
    if (total > Integer.MAX_VALUE) {
      throw new OutOfMemoryError("Escaped JSON string is too long: " + total + " characters");
    }
    return expand(str, len, (int) total);
  }

  // Copies the input to the end of the buffer and expands it toward the front,
  // so the output never needs a second buffer.
  private static String expand(final String str, final int len, final int total) {
    final char[] buf = new char[total];
    int r = total - len;
    str.getChars(0, len, buf, r);

    // r - n is the growth still to come, so a write never reaches input that
    // has not been read. At zero, the rest of the input is already in place.
    int n = 0;
    final int last = total - 4;
    while (n < r && r <= last) {
      // Read all four before writing, because the output can overlap them.
      final char a = buf[r];
      final char b = buf[r + 1];
      final char c = buf[r + 2];
      final char d = buf[r + 3];
      r += 4;
      final long word = (long) a | ((long) b << 16) | ((long) c << 32) | ((long) d << 48);
      if (specials(word) == 0) {
        buf[n] = a;
        buf[n + 1] = b;
        buf[n + 2] = c;
        buf[n + 3] = d;
        n += 4;
      } else {
        n = put(buf, n, a);
        n = put(buf, n, b);
        n = put(buf, n, c);
        n = put(buf, n, d);
      }
    }
    while (n < r) {
      final char c = buf[r++];
      n = put(buf, n, c);
    }
    return new String(buf, 0, total);
  }

  // Sets bit 15 of exactly those lanes that are below 0x20, '"' or '\\'.
  // XOR with 2 moves '"' to 0x20 and keeps controls below 0x20. Setting each
  // high bit before subtracting prevents borrows between lanes.
  private static long specials(final long word) {
    final long high = word | 0x8000800080008000L;
    final long ordinary = ((high ^ 0x0002000200020002L) - 0x0021002100210021L)
        & ((high ^ 0x005C005C005C005CL) - 0x0001000100010001L);
    return ~(ordinary | word) & 0x8000800080008000L;
  }

  private static int put(final char[] buf, final int n, final char c) {
    if (c < 0x20) {
      return putControl(buf, n, CONTROL_ESCAPES[c]);
    }
    // One for '"' or '\\', otherwise zero, without an unpredictable branch.
    // For an ordinary character, the second store replaces the backslash.
    final int escaped = (((c ^ '"') - 1) | ((c ^ '\\') - 1)) >>> 31;
    buf[n] = '\\';
    buf[n + escaped] = c;
    return n + escaped + 1;
  }

  private static int putControl(final char[] buf, int n, long escape) {
    for (int size = (int) (escape >>> 56); size > 0; --size) {
      buf[n++] = (char) (escape & 0xFF);
      escape >>>= 8;
    }
    return n;
  }

  public static String escapeQuotesChecked(final String str) {
    final int len = str.length();
    int from = 0;
    do {
      from = str.indexOf('"', from);
      if (from < 0) {
        return str;
      }
      int i = from - 1;
      if (i < 0) {
        return escapeQuotes(str, from);
      }
      if (str.charAt(i) == '\\') {
        int escapes = 1;
        while (--i >= 0) {
          if (str.charAt(i) == '\\') {
            ++escapes;
          } else {
            break;
          }
        }
        if ((escapes & 1) == 0) {
          return escapeQuotes(str, from);
        }
      } else {
        return escapeQuotes(str, from);
      }
    } while (++from < len);
    return str;
  }

  public static String escapeQuotes(final String str) {
    return escapeQuotes(str, -1);
  }

  private static String escapeQuotes(final String str, final int firstUnescapedQuote) {
    final char[] chars = str.toCharArray();
    final char[] escaped = new char[chars.length << 1];

    int from, to;
    if (firstUnescapedQuote < 0) {
      from = 0;
      to = 0;
    } else if (firstUnescapedQuote > 0) {
      System.arraycopy(chars, 0, escaped, 0, firstUnescapedQuote);
      escaped[firstUnescapedQuote] = '\\';
      from = firstUnescapedQuote;
      to = firstUnescapedQuote + 1;
    } else {
      escaped[0] = '\\';
      from = 0;
      to = 1;
    }

    char c;
    for (int escapes = 0, dest = to; ; ++to) {
      if (to == chars.length) {
        // dest distinguishes "no escape emitted" from a flush for a quote at
        // index 0, which also leaves from == 0
        if (from == 0 && dest == 0) {
          return str;
        } else {
          final int len = to - from;
          System.arraycopy(chars, from, escaped, dest, len);
          dest += len;
          return new String(escaped, 0, dest);
        }
      } else {
        c = chars[to];
        if (c == '\\') {
          escapes++;
        } else if (c == '"' && (escapes & 1) == 0) {
          final int len = to - from;
          System.arraycopy(chars, from, escaped, dest, len);
          dest += len;
          escaped[dest++] = '\\';
          from = to;
          escapes = 0;
        } else {
          escapes = 0;
        }
      }
    }
  }

  public static String escapeQuotesRemoveNewLinesChecked(final String str) {
    final int len = str.length();
    for (int from = 0; from < len; ++from) {
      final char c = str.charAt(from);
      if (c == '"') {
        int i = from - 1;
        if (i < 0) {
          return escapeQuotesRemoveNewLines(str, from);
        }
        if (str.charAt(i) == '\\') {
          int escapes = 1;
          while (--i >= 0) {
            if (str.charAt(i) == '\\') {
              ++escapes;
            } else {
              break;
            }
          }
          if ((escapes & 1) == 0) {
            return escapeQuotesRemoveNewLines(str, from);
          }
        } else {
          return escapeQuotesRemoveNewLines(str, from);
        }
      } else if (c == '\n' || c == '\r') {
        return escapeQuotesRemoveNewLines(str, from);
      }
    }
    return str;
  }

  public static String escapeQuotesRemoveNewLines(final String str) {
    return escapeQuotesRemoveNewLines(str, -1);
  }

  private static String escapeQuotesRemoveNewLines(final String str, final int firstIdx) {
    final char[] chars = str.toCharArray();
    final char[] escaped = new char[chars.length << 1];

    int from, to, dest, escapes = 0;
    if (firstIdx < 0) {
      from = 0;
      to = 0;
      dest = 0;
    } else {
      System.arraycopy(chars, 0, escaped, 0, firstIdx);
      if (chars[firstIdx] == '"') {
        escaped[firstIdx] = '\\';
        from = firstIdx;
        dest = firstIdx + 1;
      } else {
        // once the line break is gone, the backslashes before it precede what follows it
        for (int i = firstIdx; i > 0 && chars[i - 1] == '\\'; --i) {
          ++escapes;
        }
        from = firstIdx + 1;
        dest = firstIdx;
      }
      to = firstIdx + 1;
    }

    char c;
    for (; ; ++to) {
      if (to == chars.length) {
        // dest distinguishes "nothing emitted" from a flush for a quote at
        // index 0, which also leaves from == 0
        if (from == 0 && dest == 0) {
          return str;
        } else {
          final int len = to - from;
          System.arraycopy(chars, from, escaped, dest, len);
          dest += len;
          return new String(escaped, 0, dest);
        }
      } else {
        c = chars[to];
        if (c == '\\') {
          escapes++;
        } else if (c == '"' && (escapes & 1) == 0) {
          final int len = to - from;
          System.arraycopy(chars, from, escaped, dest, len);
          dest += len;
          escaped[dest++] = '\\';
          from = to;
          escapes = 0;
        } else if (c == '\n' || c == '\r') {
          final int len = to - from;
          System.arraycopy(chars, from, escaped, dest, len);
          dest += len;
          from = to + 1;
        } else {
          escapes = 0;
        }
      }
    }
  }
}
