package systems.comodal.jsoniter;

import java.math.BigDecimal;
import java.math.BigInteger;
import java.math.RoundingMode;
import java.time.Instant;
import java.util.Base64;
import java.util.Objects;

import static systems.comodal.jsoniter.ContextFieldIndexMaskedPredicate.BREAK_OUT;
import static systems.comodal.jsoniter.ValueType.*;

abstract class BaseJsonIterator implements JsonIterator {

  protected static final CharBufferFunction<String> READ_STRING_FUNCTION = String::new;

  static final int INVALID_CHAR_FOR_NUMBER = -1;

  /// Digit resolution takes the raw source value: a signed byte is negative
  /// for multibyte content and a char is unbounded, so this must range-check
  /// rather than index a table.
  static int intDigit(final int c) {
    final int digit = c - '0';
    return digit >= 0 && digit <= 9 ? digit : INVALID_CHAR_FOR_NUMBER;
  }

  private static final CharBufferFunction<BigDecimal> READ_BIG_DECIMAL_FUNCTION = (chars, offset, len) -> len == 0 ? null : new BigDecimal(chars, offset, len);

  /// Drops the `0`s at the end of the fraction from the text before converting
  /// it, so they are never converted. Anything that would need arithmetic on the
  /// value is left to the caller's `stripTrailingZeros`: a number with an
  /// exponent, or without a decimal point, is read as written.
  private static BigDecimal dropFractionZeros(final char[] chars, final int offset, final int len) {
    if (len == 0) {
      return null;
    }
    int last = offset + len - 1;
    if (chars[last] != '0') {
      // nothing to drop, so nothing else to look at
      return new BigDecimal(chars, offset, len);
    }
    do {
      if (last == offset) {
        // only zeros, so zero, with nothing to convert
        return BigDecimal.ZERO;
      }
    } while (chars[--last] == '0');
    // the zeros after last cannot be an exponent or a point
    int dot = -1;
    for (int i = offset; i <= last; ++i) {
      final char c = chars[i];
      if (c == 'e' || c == 'E' || (c == '.' && dot >= 0)) {
        // read as written, and a second point is left for BigDecimal to reject
        return new BigDecimal(chars, offset, len);
      } else if (c == '.') {
        dot = i;
      }
    }
    if (dot < 0) {
      return new BigDecimal(chars, offset, len);
    }
    if (last > dot) {
      return new BigDecimal(chars, offset, last + 1 - offset);
    }
    // Only zeros followed the point. With no digit before it either, as in ".0",
    // "-.0" or "+.0", the value is zero and the text left would not parse.
    final int intLength = dot - offset;
    return intLength == 0 || (intLength == 1 && (chars[offset] == '-' || chars[offset] == '+'))
        ? BigDecimal.ZERO
        : new BigDecimal(chars, offset, intLength);
  }

  private static final CharBufferFunction<BigInteger> READ_BIG_INTEGER_FUNCTION = (chars, offset, len) -> new BigInteger(new String(chars, offset, len));

  int head;
  int tail;

  BaseJsonIterator(final int head, final int tail) {
    this.head = head;
    this.tail = tail;
  }

  @Override
  public int mark() {
    return head;
  }

  @Override
  public JsonIterator reset(final int mark) {
    this.head = mark;
    return this;
  }

  abstract String getBufferString(final int from, final int to);

  /// Chars of JSON shown on each side of the failure position in
  /// [JsonException#context()].
  static final int ERROR_CONTEXT_RADIUS = 60;

  /// Windows the buffer around the parse position with `»` at the position
  /// and `…` marking a truncated end.
  private String contextWindow(final int pos) {
    final int from = Math.max(0, pos - ERROR_CONTEXT_RADIUS);
    // in long: near the end of a 2 GB buffer, pos + radius passes Integer.MAX_VALUE
    final int to = (int) Math.min(tail, (long) pos + ERROR_CONTEXT_RADIUS);
    // The window, the marker and two ellipses at most. A constant: a capacity
    // worked out from the positions can wrap negative past 1 GB.
    final var context = new StringBuilder(2 * ERROR_CONTEXT_RADIUS + 3);
    if (from > 0) {
      context.append('…');
    }
    context.append(getBufferString(from, pos)).append('»').append(getBufferString(pos, to));
    if (to < tail) {
      context.append('…');
    }
    return context.toString();
  }

  /// The thrown exception's message and [JsonException#context()] window the
  /// buffer around the failure with `»` at the parse position, so the
  /// offending input is adjacent to the marker: before it when the caller
  /// consumed the bad token, after it when the caller peeked.
  final JsonException reportError(final String op, final String msg) {
    final int pos = Math.min(head, tail);
    final var window = contextWindow(pos);
    throw new JsonException(op, pos, window, op + ": " + msg + ", offset: " + pos + ", context: " + window);
  }

  @Override
  public final String currentBuffer() {
    final int pos = Math.min(head, tail);
    return "offset: " + pos + ", context: " + contextWindow(pos);
  }

  abstract char readChar();

  abstract char peekChar();

  abstract char peekChar(final int offset);

  abstract int peekIntDigitChar(final int offset);

  abstract char nextToken();

  abstract char peekToken();

  // Validated literal skips: the leading character has already been consumed
  // and dispatched on, so these verify the remainder instead of blindly
  // advancing past whatever follows.
  final void skipNull() {
    if (head + 3 <= tail) {
      if (peekChar(head) != 'u' || peekChar(head + 1) != 'l' || peekChar(head + 2) != 'l') {
        throw reportError("skipNull", "expected null");
      }
      head += 3;
    } else {
      skipLiteral("ull", "skipNull", "expected null");
    }
  }

  final void skipTrue() {
    if (head + 3 <= tail) {
      if (peekChar(head) != 'r' || peekChar(head + 1) != 'u' || peekChar(head + 2) != 'e') {
        throw reportError("skipTrue", "expected true");
      }
      head += 3;
    } else {
      skipLiteral("rue", "skipTrue", "expected true");
    }
  }

  final void skipFalse() {
    if (head + 4 <= tail) {
      if (peekChar(head) != 'a' || peekChar(head + 1) != 'l' || peekChar(head + 2) != 's' || peekChar(head + 3) != 'e') {
        throw reportError("skipFalse", "expected false");
      }
      head += 4;
    } else {
      skipLiteral("alse", "skipFalse", "expected false");
    }
  }

  /// The buffer ends inside the literal: consume and validate one character
  /// at a time so truncation is reported as the invalid literal it is.
  private void skipLiteral(final String remaining, final String context, final String expected) {
    for (int i = 0, len = remaining.length(); i < len; ++i) {
      if (head == tail || peekChar(head) != remaining.charAt(i)) {
        throw reportError(context, expected);
      }
      ++head;
    }
  }

  @Override
  public final JsonIterator openArray() {
    final char c = nextToken();
    if (c == '[') {
      return this;
    } else {
      throw reportError("openArray", "expected '[' but found: " + c);
    }
  }

  @Override
  public final JsonIterator continueArray() {
    final char c = nextToken();
    if (c == ',') {
      return this;
    } else {
      throw reportError("continueArray", "expected ',' but found: " + c);
    }
  }

  @Override
  public final JsonIterator closeArray() {
    final char c = nextToken();
    if (c == ']') {
      return this;
    } else {
      throw reportError("closeArray", "expected ']' but found: " + c);
    }
  }

  @Override
  public final String readString() {
    final char c = nextToken();
    if (c == '"') {
      return parseString();
    } else if (c == 'n') {
      skipNull();
      return null;
    } else {
      throw reportError("readString", "expected string or null, but " + c);
    }
  }

  static final CharBufferFunction<byte[]> DECODE_BASE64 = (chars, offset, len) -> {
    // Narrow the base64 alphabet chars without an intermediate String, which
    // would copy them twice: once into the String and again into the byte[]
    // the decoder extracts from it.
    final byte[] ascii = new byte[len];
    for (int i = 0; i < len; ++i) {
      final char c = chars[offset + i];
      if (c > 0xFF) { // its low byte alone could be a base64 digit
        throw new IllegalArgumentException("Illegal base64 character " + Integer.toString(c, 16));
      }
      ascii[i] = (byte) c;
    }
    return Base64.getDecoder().decode(ascii);
  };

  @Override
  public byte[] decodeBase64String() {
    return applyChars(DECODE_BASE64);
  }

  abstract int parse();

  abstract void skipPastEndQuote();

  @Override
  public final <R> R applyChars(final CharBufferFunction<R> applyChars) {
    final char c = nextToken();
    if (c == '"') {
      return parse(applyChars);
    } else if (c == 'n') {
      skipNull();
      return null;
    } else {
      throw reportError("applyChars", "expected string or null, but " + c);
    }
  }

  abstract <R> R parse(final CharBufferFunction<R> applyChars);

  @Override
  public final <C, R> R applyChars(final C context, final ContextCharBufferFunction<C, R> applyChars) {
    final char c = nextToken();
    if (c == '"') {
      return parse(context, applyChars);
    } else if (c == 'n') {
      skipNull();
      return null;
    } else {
      throw reportError("applyChars", "expected string or null, but " + c);
    }
  }

  abstract <C, R> R parse(final C context, final ContextCharBufferFunction<C, R> applyChars);

  @Override
  public final int applyCharsAsInt(final CharBufferToIntFunction applyChars) {
    final char c = nextToken();
    if (c == '"') {
      return parse(applyChars);
    } else if (c == 'n') {
      skipNull();
      return applyChars.applyAsInt(new char[0], 0, 0);
    } else {
      throw reportError("applyCharsAsInt", "expected string or null, but " + c);
    }
  }

  abstract int parse(final CharBufferToIntFunction applyChars);

  @Override
  public final <C> int applyCharsAsInt(final C context, final ContextCharBufferToIntFunction<C> applyChars) {
    final char c = nextToken();
    if (c == '"') {
      return parse(context, applyChars);
    } else if (c == 'n') {
      skipNull();
      return applyChars.applyAsInt(context, new char[0], 0, 0);
    } else {
      throw reportError("applyCharsAsInt", "expected string or null, but " + c);
    }
  }

  abstract <C> int parse(final C context, final ContextCharBufferToIntFunction<C> applyChars);

  @Override
  public final long applyCharsAsLong(final CharBufferToLongFunction applyChars) {
    final char c = nextToken();
    if (c == '"') {
      return parse(applyChars);
    } else if (c == 'n') {
      skipNull();
      return applyChars.applyAsLong(new char[0], 0, 0);
    } else {
      throw reportError("applyCharsAsLong", "expected string or null, but " + c);
    }
  }

  abstract long parse(final CharBufferToLongFunction applyChars);

  @Override
  public final <C> long applyCharsAsLong(final C context, final ContextCharBufferToLongFunction<C> applyChars) {
    final char c = nextToken();
    if (c == '"') {
      return parse(context, applyChars);
    } else if (c == 'n') {
      skipNull();
      return applyChars.applyAsLong(context, new char[0], 0, 0);
    } else {
      throw reportError("applyCharsAsLong", "expected string or null, but " + c);
    }
  }

  abstract <C> long parse(final C context, final ContextCharBufferToLongFunction<C> applyChars);

  @Override
  public final boolean testChars(final CharBufferPredicate testChars) {
    final char c = nextToken();
    if (c == '"') {
      return parse(testChars);
    } else if (c == 'n') {
      skipNull();
      return false;
    } else {
      throw reportError("testChars", "expected string or null, but " + c);
    }
  }

  abstract boolean parse(final CharBufferPredicate testChars);

  @Override
  public final <C> boolean testChars(final C context, final ContextCharBufferPredicate<C> testChars) {
    final char c = nextToken();
    if (c == '"') {
      return parse(context, testChars);
    } else if (c == 'n') {
      skipNull();
      return false;
    } else {
      throw reportError("testChars", "expected string or null, but " + c);
    }
  }

  abstract <C> boolean parse(final C context, final ContextCharBufferPredicate<C> testChars);

  @Override
  public final void consumeChars(final CharBufferConsumer testChars) {
    final char c = nextToken();
    if (c == '"') {
      parse(testChars);
    } else if (c == 'n') {
      skipNull();
    } else {
      throw reportError("consumeChars", "expected string or null, but " + c);
    }
  }

  abstract void parse(final CharBufferConsumer testChars);

  @Override
  public final <C> void consumeChars(final C context, final ContextCharBufferConsumer<C> testChars) {
    final char c = nextToken();
    if (c == '"') {
      parse(context, testChars);
    } else if (c == 'n') {
      skipNull();
    } else {
      throw reportError("consumeChars", "expected string or null, but " + c);
    }
  }

  abstract <C> void parse(final C context, final ContextCharBufferConsumer<C> testChars);

  /// Compares the field name whose opening quote was just consumed against
  /// `field`, leaving head past the closing quote. Implementations compare in
  /// place against the buffer and only fall back to an unescaping parse when
  /// the name contains escapes or the buffer may need to be refilled.
  abstract boolean parseFieldEquals(final String field);

  @Override
  public final JsonIterator skipUntil(final String field) {
    char c;
    for (boolean match; ; ) {
      if ((c = nextToken()) == ',') {
        c = nextToken();
        if (c != '"') {
          throw reportError("skipUntil", "expected string field, but " + c);
        } else {
          match = parseFieldEquals(field);
          if ((c = nextToken()) != ':') {
            throw reportError("skipUntil", "expected :, but " + c);
          } else if (match) {
            return this;
          } else {
            skip();
          }
        }
      } else if (c == '{') {
        c = nextToken();
        if (c == '"') {
          match = parseFieldEquals(field);
          if ((c = nextToken()) != ':') {
            throw reportError("skipUntil", "expected :, but " + c);
          } else if (match) {
            return this;
          } else {
            skip();
          }
        } else if (c == '}') { // end of object
          return null;
        } else {
          throw reportError("skipUntil", "expected \" after {");
        }
      } else if (c == '}') {
        return null;
      } else {
        throw reportError("skipUntil", "expected [\\{\\}n], but found: " + c);
      }
    }
  }

  protected String parseString() {
    return parse(READ_STRING_FUNCTION);
  }

  public final JsonIterator skipObjField() {
    char c = nextToken();
    if (c == ',') {
      c = nextToken();
      if (c != '"') {
        throw reportError("skipObjField", "expected string field, but " + c);
      } else {
        skipPastEndQuote();
        if ((c = nextToken()) == ':') {
          return this;
        } else {
          throw reportError("skipObjField", "expected :, but " + c);
        }
      }
    } else if (c == '{') {
      c = nextToken();
      if (c == '"') {
        skipPastEndQuote();
        if ((c = nextToken()) == ':') {
          return this;
        } else {
          throw reportError("skipObjField", "expected :, but " + c);
        }
      } else if (c == '}') { // empty object
        return null;
      } else {
        throw reportError("skipObjField", "expected \" after {");
      }
    } else if (c == '}') { // end of object
      return null;
    } else if (c == 'n') {
      skipNull();
      return null;
    } else {
      throw reportError("skipObjField", "expected [,{}n], but found: " + c);
    }
  }

  @Override
  public final JsonIterator closeObj() {
    final char c = nextToken();
    if (c == '}') {
      return this;
    } else {
      throw reportError("closeObj", "expected '}' but found: " + c);
    }
  }

  @Override
  public final void testObject(final FieldBufferPredicate fieldBufferFunction) {
    char c;
    for (int offset, len; ; ) {
      if ((c = nextToken()) == ',') {
        c = nextToken();
        if (c != '"') {
          throw reportError("testObject", "expected string field, but " + c);
        } else {
          offset = head;
          len = parse();
          if ((c = nextToken()) != ':') {
            throw reportError("testObject", "expected :, but " + c);
          } else if (breakOut(fieldBufferFunction, offset, len)) {
            return;
          }
        }
      } else if (c == '{') {
        c = nextToken();
        if (c == '"') {
          offset = head;
          len = parse();
          if ((c = nextToken()) != ':') {
            throw reportError("testObject", "expected :, but " + c);
          } else if (breakOut(fieldBufferFunction, offset, len)) {
            return;
          }
        } else if (c == '}') { // end of object
          return;
        } else {
          throw reportError("testObject", "expected \" after {");
        }
      } else if (c == '}') {
        return;
      } else if (c == 'n') {
        skipNull();
        return;
      } else {
        throw reportError("testObject", "expected [,{}n], but found: " + c);
      }
    }
  }

  abstract boolean breakOut(final FieldBufferPredicate fieldBufferFunction, final int offset, final int len);

  @Override
  public final <C> C testObject(final C context, final ContextFieldBufferPredicate<C> fieldBufferFunction) {
    char c;
    for (int offset, len; ; ) {
      if ((c = nextToken()) == ',') {
        c = nextToken();
        if (c != '"') {
          throw reportError("testObject", "expected string field, but " + c);
        }
        offset = head;
        len = parse();
        if ((c = nextToken()) != ':') {
          throw reportError("testObject", "expected :, but " + c);
        } else if (breakOut(context, fieldBufferFunction, offset, len)) {
          return context;
        }
      } else if (c == '{') {
        c = nextToken();
        if (c == '"') {
          offset = head;
          len = parse();
          if ((c = nextToken()) != ':') {
            throw reportError("testObject", "expected :, but " + c);
          } else if (breakOut(context, fieldBufferFunction, offset, len)) {
            return context;
          }
        } else if (c == '}') { // end of object
          return context;
        } else {
          throw reportError("testObject", "expected \" after {");
        }
      } else if (c == '}') {
        return context;
      } else if (c == 'n') {
        skipNull();
        return context;
      } else {
        throw reportError("testObject", "expected [,{}n], but found: " + c);
      }
    }
  }

  abstract <C> boolean breakOut(final C context,
                                final ContextFieldBufferPredicate<C> fieldBufferFunction,
                                final int offset, final int len);

  /// Positions head past the field name's closing quote and stashes the
  /// decoded name span for the matchField hook. The returned length is only
  /// meaningful to the same subclass's hooks. Unescaped names are kept as a
  /// zero-copy span of the underlying buffer.
  abstract int parseFieldName();

  /// Resolves the field name span stashed by [#parseFieldName()] against the
  /// matcher.
  abstract int matchField(final FieldMatcher matcher, final int len);

  /// Decodes the span stashed by [#parseFieldName()] to a String — error
  /// reporting only, off the match fast path.
  abstract String fieldString(final int len);

  @Override
  public final void testObject(final FieldMatcher matcher, final FieldIndexPredicate fieldPredicate) {
    char c;
    for (int len; ; ) {
      if ((c = nextToken()) == ',') {
        c = nextToken();
        if (c != '"') {
          throw reportError("testObject", "expected string field, but " + c);
        } else {
          len = parseFieldName();
          if ((c = nextToken()) != ':') {
            throw reportError("testObject", "expected :, but " + c);
          } else if (!fieldPredicate.test(matchField(matcher, len), this)) {
            return;
          }
        }
      } else if (c == '{') {
        c = nextToken();
        if (c == '"') {
          len = parseFieldName();
          if ((c = nextToken()) != ':') {
            throw reportError("testObject", "expected :, but " + c);
          } else if (!fieldPredicate.test(matchField(matcher, len), this)) {
            return;
          }
        } else if (c == '}') { // end of object
          return;
        } else {
          throw reportError("testObject", "expected \" after {");
        }
      } else if (c == '}') {
        return;
      } else if (c == 'n') {
        skipNull();
        return;
      } else {
        throw reportError("testObject", "expected [,{}n], but found: " + c);
      }
    }
  }

  @Override
  public final <C> C testObject(final C context,
                                final FieldMatcher matcher,
                                final ContextFieldIndexPredicate<C> fieldPredicate) {
    char c;
    for (int len; ; ) {
      if ((c = nextToken()) == ',') {
        c = nextToken();
        if (c != '"') {
          throw reportError("testObject", "expected string field, but " + c);
        }
        len = parseFieldName();
        if ((c = nextToken()) != ':') {
          throw reportError("testObject", "expected :, but " + c);
        } else if (!fieldPredicate.test(context, matchField(matcher, len), this)) {
          return context;
        }
      } else if (c == '{') {
        c = nextToken();
        if (c == '"') {
          len = parseFieldName();
          if ((c = nextToken()) != ':') {
            throw reportError("testObject", "expected :, but " + c);
          } else if (!fieldPredicate.test(context, matchField(matcher, len), this)) {
            return context;
          }
        } else if (c == '}') { // end of object
          return context;
        } else {
          throw reportError("testObject", "expected \" after {");
        }
      } else if (c == '}') {
        return context;
      } else if (c == 'n') {
        skipNull();
        return context;
      } else {
        throw reportError("testObject", "expected [,{}n], but found: " + c);
      }
    }
  }

  @Override
  public final <C> C testObject(final C context,
                                final FieldMatcher matcher,
                                final ContextFieldIndexMaskedPredicate<C> fieldPredicate) {
    char c;
    long mask = 0;
    for (int len; ; ) {
      if ((c = nextToken()) == ',') {
        c = nextToken();
        if (c != '"') {
          throw reportError("testObject", "expected string field, but " + c);
        }
        len = parseFieldName();
        if ((c = nextToken()) != ':') {
          throw reportError("testObject", "expected :, but " + c);
        } else if ((mask = fieldPredicate.test(context, mask, matchField(matcher, len), this)) == BREAK_OUT) {
          return context;
        }
      } else if (c == '{') {
        c = nextToken();
        if (c == '"') {
          len = parseFieldName();
          if ((c = nextToken()) != ':') {
            throw reportError("testObject", "expected :, but " + c);
          } else if ((mask = fieldPredicate.test(context, mask, matchField(matcher, len), this)) == BREAK_OUT) {
            return context;
          }
        } else if (c == '}') { // end of object
          return context;
        } else {
          throw reportError("testObject", "expected \" after {");
        }
      } else if (c == '}') {
        return context;
      } else if (c == 'n') {
        skipNull();
        return context;
      } else {
        throw reportError("testObject", "expected [,{}n], but found: " + c);
      }
    }
  }

  @Override
  public final int matchString(final FieldMatcher matcher) {
    final char c = nextToken();
    if (c == '"') {
      // A string value scans identically to a field name.
      final int len = parseFieldName();
      return matchField(matcher, len);
    } else if (c == 'n') {
      skipNull();
      return -1;
    } else {
      throw reportError("matchString", "expected string or null, but " + c);
    }
  }

  @Override
  public final int matchStringOrThrow(final FieldMatcher matcher) {
    final char c = nextToken();
    if (c == '"') {
      final int len = parseFieldName();
      final int fieldIndex = matchField(matcher, len);
      if (fieldIndex < 0) {
        throw reportError("matchStringOrThrow", "unmatched value \"" + fieldString(len) + '"');
      }
      return fieldIndex;
    } else {
      throw reportError("matchStringOrThrow", "expected string, but " + c);
    }
  }

  @Override
  public final <R> R applyObject(final FieldBufferFunction<R> fieldBufferFunction) {
    char c = nextToken();
    if (c == ',') {
      c = nextToken();
      if (c != '"') {
        throw reportError("applyObject", "expected string field, but " + c);
      } else {
        final int offset = head;
        final int len = parse();
        if ((c = nextToken()) != ':') {
          throw reportError("applyObject", "expected :, but " + c);
        } else {
          return apply(fieldBufferFunction, offset, len);
        }
      }
    } else if (c == '{') {
      c = nextToken();
      if (c == '"') {
        final int offset = head;
        final int len = parse();
        if ((c = nextToken()) != ':') {
          throw reportError("applyObject", "expected :, but " + c);
        } else {
          return apply(fieldBufferFunction, offset, len);
        }
      } else if (c == '}') { // end of object
        return null;
      } else {
        throw reportError("applyObject", "expected \" after {");
      }
    } else if (c == '}') {
      return null;
    } else if (c == 'n') {
      skipNull();
      return null;
    } else {
      throw reportError("applyObject", "expected [,{}n], but found: " + c);
    }
  }

  abstract <R> R apply(final FieldBufferFunction<R> fieldBufferFunction, final int offset, final int len);

  @Override
  public final <C, R> R applyObject(final C context, final ContextFieldBufferFunction<C, R> fieldBufferFunction) {
    char c = nextToken();
    if (c == ',') {
      c = nextToken();
      if (c != '"') {
        throw reportError("applyObject", "expected string field, but " + c);
      } else {
        final int offset = head;
        final int len = parse();
        if ((c = nextToken()) != ':') {
          throw reportError("applyObject", "expected :, but " + c);
        } else {
          return apply(context, fieldBufferFunction, offset, len);
        }
      }
    } else if (c == '{') {
      c = nextToken();
      if (c == '"') {
        final int offset = head;
        final int len = parse();
        if ((c = nextToken()) != ':') {
          throw reportError("applyObject", "expected :, but " + c);
        } else {
          return apply(context, fieldBufferFunction, offset, len);
        }
      } else if (c == '}') { // end of object
        return null;
      } else {
        throw reportError("applyObject", "expected \" after {");
      }
    } else if (c == '}') {
      return null;
    } else if (c == 'n') {
      skipNull();
      return null;
    } else {
      throw reportError("applyObject", "expected [,{}n], but found: " + c);
    }
  }

  abstract <C, R> R apply(final C context,
                          final ContextFieldBufferFunction<C, R> fieldBufferFunction,
                          final int offset,
                          final int len);

  private static final CharBufferToDoubleFunction READ_DOUBLE_FUNCTION = DoubleParser::parse;

  @Override
  public final double readDouble() {
    try {
      return readAsDouble("readDouble", READ_DOUBLE_FUNCTION);
    } catch (final NumberFormatException e) {
      throw reportError("readDouble", e.toString());
    }
  }

  // A float widens to double losslessly, so readFloat shares the double-valued
  // plumbing; the parse itself is binary32-parameterized because narrowing a
  // parsed double would double-round.
  private static final CharBufferToDoubleFunction READ_FLOAT_FUNCTION = DoubleParser::parseFloat;

  @Override
  public final float readFloat() {
    try {
      return (float) readAsDouble("readFloat", READ_FLOAT_FUNCTION);
    } catch (final NumberFormatException e) {
      throw reportError("readFloat", e.toString());
    }
  }

  private double readAsDouble(final String op, final CharBufferToDoubleFunction parseChars) {
    final var valueType = whatIsNext();
    if (valueType == NUMBER) {
      return parseNumber(parseChars, parseNumber());
    } else if (valueType == STRING) {
      nextToken();
      return parse(parseChars);
    } else {
      throw reportError(op, "Must be a number or string but found " + valueType);
    }
  }

  abstract double parse(final CharBufferToDoubleFunction applyChars);

  abstract double parseNumber(final CharBufferToDoubleFunction applyChars, final int len);

  @Override
  public final BigDecimal readBigDecimal() {
    return readBigDecimal(READ_BIG_DECIMAL_FUNCTION);
  }

  @Override
  public final BigDecimal readBigDecimalDropZeroes() {
    // Referenced here rather than from a static field: PIT does not mutate a
    // private method or lambda that only this class's static initializer reaches.
    return readBigDecimal(BaseJsonIterator::dropFractionZeros);
  }

  private BigDecimal readBigDecimal(final CharBufferFunction<BigDecimal> parseChars) {
    final var valueType = whatIsNext();
    if (valueType == STRING) {
      return applyChars(parseChars);
    } else if (valueType == NUMBER) {
      return parseBigDecimal(parseChars);
    } else if (valueType == NULL) {
      skip();
      return null;
    } else {
      throw reportError("readBigDecimal", "Must be a number, string or null but found " + valueType);
    }
  }

  /// Past this, an exponent can only make a nonzero value too large or move
  /// every digit below the units, whatever the scale and the number of digits.
  private static final long EXPONENT_LIMIT = 100_000_000_000L;

  @Override
  public final long readUnscaledAsLong(final int scale) {
    return readUnscaledAsLong(scale, RoundingMode.DOWN);
  }

  @Override
  public final long readUnscaledAsLong(final int scale, final RoundingMode roundingMode) {
    if (scale < 0) {
      throw new IllegalArgumentException("scale must not be negative: " + scale);
    }
    Objects.requireNonNull(roundingMode, "roundingMode");
    char c = nextToken();
    final var valueType = ValueType.of(c);
    final boolean closeString = valueType == STRING;
    if (closeString) {
      c = nextToken();
    } else if (valueType != NUMBER) {
      throw reportError("readUnscaledAsLong", "Must be a number, string but found " + valueType);
    }
    final boolean negative = c == '-';
    if (negative) {
      c = readChar();
    }
    if (intDigit(c) == INVALID_CHAR_FOR_NUMBER) {
      throw reportError("readUnscaledAsLong", "expected 0~9");
    }
    // The whole number is scanned before any digit is used, because the
    // exponent at its end decides which digits land in the result.
    final int first = head - 1;
    int i = head;
    if (c == '0') {
      if (i < tail && intDigit(peekChar(i)) != INVALID_CHAR_FOR_NUMBER) {
        throw reportError("readUnscaledAsLong", "leading zero is invalid");
      }
    } else {
      while (i < tail && intDigit(peekChar(i)) != INVALID_CHAR_FOR_NUMBER) {
        ++i;
      }
    }
    final int intDigits = i - first;
    int fractionDigits = 0;
    if (i < tail && peekChar(i) == '.') {
      final int fractionStart = ++i;
      while (i < tail && intDigit(peekChar(i)) != INVALID_CHAR_FOR_NUMBER) {
        ++i;
      }
      fractionDigits = i - fractionStart;
    }
    long exponent = 0;
    if (i < tail && (peekChar(i) == 'e' || peekChar(i) == 'E')) {
      boolean negativeExponent = false;
      if (++i < tail && (peekChar(i) == '-' || peekChar(i) == '+')) {
        negativeExponent = peekChar(i++) == '-';
      }
      final int exponentStart = i;
      for (int digit; i < tail && (digit = intDigit(peekChar(i))) != INVALID_CHAR_FOR_NUMBER; ++i) {
        if (exponent < EXPONENT_LIMIT) {
          exponent = exponent * 10 + digit;
        }
      }
      if (i == exponentStart) {
        head = i;
        throw reportError("readUnscaledAsLong", "expected 0~9 in the exponent");
      }
      if (negativeExponent) {
        exponent = -exponent;
      }
    }
    head = i;

    // The digits, read as one whole number, are scaled by 10^(scale + exponent
    // - fractionDigits). That keeps the first `keep` of them, in long because
    // the exponent can be anything.
    final int digits = intDigits + fractionDigits;
    final long keep = (long) digits + scale + exponent - fractionDigits;
    final int kept = (int) Math.max(0, Math.min(keep, digits));
    // Accumulated as a negative magnitude, which can reach Long.MIN_VALUE.
    long value = 0;
    for (int d = 0; d < kept; ++d) {
      value = appendDigit(value, digitAt(first, intDigits, d));
    }
    int nextDigit = 0;
    boolean nonzeroAfter = false;
    if (keep < digits) {
      int d = (int) Math.max(0, keep);
      if (keep >= 0) {
        nextDigit = digitAt(first, intDigits, d++);
      }
      for (; d < digits && !nonzeroAfter; ++d) {
        nonzeroAfter = digitAt(first, intDigits, d) != 0;
      }
    } else if (value != 0) {
      // A nonzero value passes the long limit within 19 multiplications by 10,
      // so 19 passes decide it whatever the exponent.
      for (long zeros = Math.min(keep - digits, 19); zeros > 0; --zeros) {
        value = appendDigit(value, 0);
      }
    }
    if (roundsAway(roundingMode, negative, value, nextDigit, nonzeroAfter)) {
      if (value == Long.MIN_VALUE) {
        throw reportError("readUnscaledAsLong", "value is too large for long");
      }
      --value;
    }
    if (closeString && nextToken() != '"') {
      throw reportError("readUnscaledAsLong", "number string did not close with a quote");
    }
    if (negative) {
      return value;
    } else if (value == Long.MIN_VALUE) {
      throw reportError("readUnscaledAsLong", "value is too large for long");
    } else {
      return -value;
    }
  }

  /// The digit at `index` of the number's integer digits followed by its
  /// fraction digits, skipping the decimal point between them.
  private int digitAt(final int first, final int intDigits, final int index) {
    return peekChar(index < intDigits ? first + index : first + index + 1) - '0';
  }

  private long appendDigit(final long negativeMagnitude, final int digit) {
    if (negativeMagnitude < -922337203685477580L // Long.MIN_VALUE / 10
        || (negativeMagnitude == -922337203685477580L && digit > 8)) {
      throw reportError("readUnscaledAsLong", "value is too large for long");
    }
    return negativeMagnitude * 10 - digit;
  }

  /// Whether the magnitude kept so far goes up by one. `nextDigit` is the first
  /// dropped digit; `nonzeroAfter` says whether any later one is nonzero.
  private boolean roundsAway(final RoundingMode mode,
                             final boolean negative,
                             final long negativeMagnitude,
                             final int nextDigit,
                             final boolean nonzeroAfter) {
    final boolean dropped = nextDigit != 0 || nonzeroAfter;
    return switch (mode) {
      case DOWN -> false;
      case UP -> dropped;
      case CEILING -> dropped && !negative;
      case FLOOR -> dropped && negative;
      case HALF_UP -> nextDigit >= 5;
      case HALF_DOWN -> nextDigit > 5 || (nextDigit == 5 && nonzeroAfter);
      case HALF_EVEN -> nextDigit > 5 || (nextDigit == 5 && (nonzeroAfter || (negativeMagnitude & 1) != 0));
      case UNNECESSARY -> {
        if (dropped) {
          throw reportError("readUnscaledAsLong", "value needs more decimal places than the scale");
        }
        yield false;
      }
    };
  }

  abstract BigDecimal parseBigDecimal(final CharBufferFunction<BigDecimal> parseChars);

  @Override
  public final BigInteger readBigInteger() {
    final var valueType = whatIsNext();
    if (valueType == NUMBER) {
      return new BigInteger(readNumberAsString());
    } else if (valueType == STRING) {
      return applyChars(READ_BIG_INTEGER_FUNCTION);
    } else if (valueType == NULL) {
      skip();
      return null;
    } else {
      throw reportError("readBigInteger", "Must be a number, string or null but found " + valueType);
    }
  }

  @Override
  public final Instant readDateTime() {
    return applyChars(InstantParser.INSTANT_PARSER);
  }

  @Override
  public final Instant readInstant() {
    return applyChars(InstantParser::parseStrict);
  }

  @Override
  public String readNumberOrNumberString() {
    final var valueType = whatIsNext();
    if (valueType == NUMBER) {
      return readNumberAsString();
    } else if (valueType == STRING) {
      return readString();
    } else if (valueType == NULL) {
      skip();
      return null;
    } else {
      throw reportError("readNumberOrNumberString", "Must be a number, string or null but found " + valueType);
    }
  }

  @Override
  public final ValueType whatIsNext() {
    return ValueType.of(peekToken());
  }

  private void skipUntilBreak() {
    for (int i = head; ; i++) {
      if (i == tail) {
        head = tail;
        return;
      }
      switch (peekChar(i)) {
        case ' ', '\t', '\n', '\r', ',', '}', ']' -> {
          head = i;
          return;
        }
      }
    }
  }

  private void skipArray() {
    char c;
    for (int i = head, level = 1; ; i++) {
      if (i == tail) {
        throw reportError("skipArray", "incomplete array");
      }
      if ((c = peekChar(i)) == '"') { // If inside string, skip it
        head = i + 1;
        skipPastEndQuote();
        i = head - 1;
      } else if (c == '[') { // If open symbol, increase level
        level++;
      } else if (c == ']') { // If close symbol, increase level
        level--;
        // If we have returned to the original level, we're done
        if (level == 0) {
          head = i + 1;
          return;
        }
      }
    }
  }

  private void skipObject() {
    char c;
    for (int i = head, level = 1; ; i++) {
      if (i == tail) {
        throw reportError("skipObject", "incomplete object");
      }
      if ((c = peekChar(i)) == '"') { // If inside string, skip it
        head = i + 1;
        skipPastEndQuote();
        i = head - 1; // it will be i++ soon
      } else if (c == '{') { // If open symbol, increase level
        level++;
      } else if (c == '}') { // If close symbol, increase level
        level--;
        // If we have returned to the original level, we're done
        if (level == 0) {
          head = i + 1;
          return;
        }
      }
    }
  }

  @Override
  public final JsonIterator skip() {
    final char c = nextToken();
    switch (c) {
      case '"' -> skipPastEndQuote();
      case '-', '0', '1', '2', '3', '4', '5', '6', '7', '8', '9' -> skipUntilBreak();
      case 't' -> skipTrue();
      case 'n' -> skipNull();
      case 'f' -> skipFalse();
      case '[' -> skipArray();
      case '{' -> skipObject();
      default -> throw reportError("skip", "Cannot skip: " + c);
    }
    return this;
  }

  @Override
  public final boolean readNull() {
    final char c = peekToken();
    if (c == 'n') {
      ++head; // 'n'
      skipNull();
      return true;
    } else {
      return false;
    }
  }

  @Override
  public final boolean readBoolean() {
    final char c = nextToken();
    if (c == 't') {
      skipTrue();
      return true;
    } else if (c == 'f') {
      skipFalse();
      return false;
    } else {
      throw reportError("readBoolean", "expected t or f, found: " + c);
    }
  }

  private void assertNotLeadingZero() {
    if (head == tail) {
      return;
    }
    final int peek = peekChar();
    if (intDigit(peek) != INVALID_CHAR_FOR_NUMBER) {
      throw reportError("assertNotLeadingZero", "leading zero is invalid");
    }
  }

  private int readIntSlowPath(int value) {
    value = -value; // add negatives to avoid redundant checks for Integer.MIN_VALUE on each iteration
    for (int i = head, ind; ; i++) {
      if (i == tail) {
        head = tail;
        return -value;
      }
      ind = peekIntDigitChar(i);
      if (ind == INVALID_CHAR_FOR_NUMBER) {
        head = i;
        return -value;
      } else if (value < -214748364) { // limit / 10
        throw reportError("readIntSlowPath", "value is too large for int");
      } else {
        value = (value << 3) + (value << 1) - ind;
        if (value >= 0) {
          throw reportError("readIntSlowPath", "value is too large for int");
        }
      }
    }
  }

  private int readInt(final char c) {
    final int ind = intDigit(c);
    if (ind == 0) {
      assertNotLeadingZero();
      return 0;
    } else if (ind == INVALID_CHAR_FOR_NUMBER) {
      throw reportError("readInt", "expected 0~9");
    } else if (tail - head > 9) {
      int i = head;
      final int ind2 = peekIntDigitChar(i);
      if (ind2 == INVALID_CHAR_FOR_NUMBER) {
        head = i;
        return ind;
      }
      final int ind3 = peekIntDigitChar(++i);
      if (ind3 == INVALID_CHAR_FOR_NUMBER) {
        head = i;
        return ind * 10 + ind2;
      }
      final int ind4 = peekIntDigitChar(++i);
      if (ind4 == INVALID_CHAR_FOR_NUMBER) {
        head = i;
        return ind * 100 + ind2 * 10 + ind3;
      }
      final int ind5 = peekIntDigitChar(++i);
      if (ind5 == INVALID_CHAR_FOR_NUMBER) {
        head = i;
        return ind * 1000 + ind2 * 100 + ind3 * 10 + ind4;
      }
      final int ind6 = peekIntDigitChar(++i);
      if (ind6 == INVALID_CHAR_FOR_NUMBER) {
        head = i;
        return ind * 10000 + ind2 * 1000 + ind3 * 100 + ind4 * 10 + ind5;
      }
      final int ind7 = peekIntDigitChar(++i);
      if (ind7 == INVALID_CHAR_FOR_NUMBER) {
        head = i;
        return ind * 100000 + ind2 * 10000 + ind3 * 1000 + ind4 * 100 + ind5 * 10 + ind6;
      }
      final int ind8 = peekIntDigitChar(++i);
      if (ind8 == INVALID_CHAR_FOR_NUMBER) {
        head = i;
        return ind * 1000000 + ind2 * 100000 + ind3 * 10000 + ind4 * 1000 + ind5 * 100 + ind6 * 10 + ind7;
      }
      final int result = ind * 10000000 + ind2 * 1000000 + ind3 * 100000 + ind4 * 10000 + ind5 * 1000 + ind6 * 100 + ind7 * 10 + ind8;
      head = ++i;
      if (peekIntDigitChar(i) == INVALID_CHAR_FOR_NUMBER) {
        return result;
      } else {
        return readIntSlowPath(result);
      }
    }
    return readIntSlowPath(ind);
  }

  @Override
  public final int readInt() {
    final char c = nextToken();
    if (c == '"') {
      if (peekToken() == '"') {
        throw reportError("readInt", "expected a number inside the quotes");
      }
      final int val = readInt();
      if (nextToken() != '"') {
        throw reportError("readInt", "Lenient parsing of number string did not close with a quote.");
      }
      return val;
    } else if (c == '-') {
      return -readInt(readChar());
    } else {
      final int val = readInt(c);
      if (-val == Integer.MIN_VALUE) {
        throw reportError("readInt", "value is too large for int");
      } else {
        return val;
      }
    }
  }

  @Override
  public final short readShort() {
    final int v = readInt();
    if (Short.MIN_VALUE <= v && v <= Short.MAX_VALUE) {
      return (short) v;
    } else {
      throw reportError("readShort", "short overflow: " + v);
    }
  }

  private long readLongSlowPath(long value) {
    value = -value; // add negatives to avoid redundant checks for Long.MIN_VALUE on each iteration
    for (int i = head, ind; ; i++) {
      if (i == tail) {
        head = tail;
        return -value;
      }
      ind = peekIntDigitChar(i);
      if (ind == INVALID_CHAR_FOR_NUMBER) {
        head = i;
        return -value;
      } else if (value < -922337203685477580L) { // limit / 10
        throw reportError("readLongSlowPath", "value is too large for long");
      } else {
        value = (value << 3) + (value << 1) - ind;
        if (value >= 0) {
          throw reportError("readLongSlowPath", "value is too large for long");
        }
      }
    }
  }

  private long readLong(final char c) {
    final long ind = intDigit(c);
    if (ind == 0) {
      assertNotLeadingZero();
      return 0;
    } else if (ind == INVALID_CHAR_FOR_NUMBER) {
      throw reportError("readLong", "expected 0~9");
    } else if (tail - head > 9) {
      int i = head;
      final int ind2 = peekIntDigitChar(i);
      if (ind2 == INVALID_CHAR_FOR_NUMBER) {
        head = i;
        return ind;
      }
      final int ind3 = peekIntDigitChar(++i);
      if (ind3 == INVALID_CHAR_FOR_NUMBER) {
        head = i;
        return ind * 10 + ind2;
      }
      final int ind4 = peekIntDigitChar(++i);
      if (ind4 == INVALID_CHAR_FOR_NUMBER) {
        head = i;
        return ind * 100 + ind2 * 10L + ind3;
      }
      final int ind5 = peekIntDigitChar(++i);
      if (ind5 == INVALID_CHAR_FOR_NUMBER) {
        head = i;
        return ind * 1000 + ind2 * 100L + ind3 * 10L + ind4;
      }
      final int ind6 = peekIntDigitChar(++i);
      if (ind6 == INVALID_CHAR_FOR_NUMBER) {
        head = i;
        return ind * 10000 + ind2 * 1000L + ind3 * 100L + ind4 * 10L + ind5;
      }
      final int ind7 = peekIntDigitChar(++i);
      if (ind7 == INVALID_CHAR_FOR_NUMBER) {
        head = i;
        return ind * 100000 + ind2 * 10000L + ind3 * 1000L + ind4 * 100L + ind5 * 10L + ind6;
      }
      final int ind8 = peekIntDigitChar(++i);
      if (ind8 == INVALID_CHAR_FOR_NUMBER) {
        head = i;
        return ind * 1000000 + ind2 * 100000L + ind3 * 10000L + ind4 * 1000L + ind5 * 100L + ind6 * 10L + ind7;
      }
      final long result = ind * 10000000 + ind2 * 1000000L + ind3 * 100000L + ind4 * 10000L + ind5 * 1000L + ind6 * 100L + ind7 * 10L + ind8;
      head = ++i;
      if (peekIntDigitChar(i) == INVALID_CHAR_FOR_NUMBER) {
        return result;
      } else {
        return readLongSlowPath(result);
      }
    }
    return readLongSlowPath(ind);
  }

  @Override
  public final long readLong() {
    final char c = nextToken();
    if (c == '"') {
      if (peekToken() == '"') {
        throw reportError("readLong", "expected a number inside the quotes");
      }
      final long val = readLong();
      if (nextToken() != '"') {
        throw reportError("readLong", "Lenient parsing of number string did not close with a quote.");
      }
      return val;
    } else if (c == '-') {
      return -readLong(readChar());
    } else {
      final long val = readLong(c);
      if (-val == Long.MIN_VALUE) {
        throw reportError("readLong", "value is too large for long");
      } else {
        return val;
      }
    }
  }

  @Override
  public final boolean readArray() {
    final char c = nextToken();
    if (c == '[') {
      if (peekToken() == ']') {
        head++;
        return false;
      }
      return true;
    } else if (c == ',') {
      return true;
    } else if (c == ']') {
      return false;
    } else if (c == 'n') {
      skipNull();
      return false;
    } else {
      throw reportError("readArray", "expected [ or , or n or ], but found: " + c);
    }
  }

  @Override
  public final String readNumberAsString() {
    return parsedNumberAsString(parseNumber());
  }

  abstract int parseNumber();

  abstract String parsedNumberAsString(final int len);

  @Override
  public final <R> R applyNumberChars(final CharBufferFunction<R> applyChars) {
    return parseNumber(applyChars, parseNumber());
  }

  abstract <R> R parseNumber(final CharBufferFunction<R> applyChars, final int len);

  @Override
  public final <C, R> R applyNumberChars(final C context, final ContextCharBufferFunction<C, R> applyChars) {
    return parseNumber(context, applyChars, parseNumber());
  }

  abstract <C, R> R parseNumber(final C context,
                                final ContextCharBufferFunction<C, R> applyChars,
                                final int len);

  @Override
  public final int applyNumberCharsAsInt(final CharBufferToIntFunction applyChars) {
    return parseNumber(applyChars, parseNumber());
  }

  abstract int parseNumber(final CharBufferToIntFunction applyChars, final int len);

  @Override
  public final <C> int applyNumberCharsAsInt(final C context, final ContextCharBufferToIntFunction<C> applyChars) {
    return parseNumber(context, applyChars, parseNumber());
  }

  abstract <C> int parseNumber(final C context,
                               final ContextCharBufferToIntFunction<C> applyChars,
                               final int len);

  @Override
  public final long applyNumberCharsAsLong(final CharBufferToLongFunction applyChars) {
    return parseNumber(applyChars, parseNumber());
  }

  abstract long parseNumber(final CharBufferToLongFunction applyChars, final int len);

  @Override
  public final <C> long applyNumberCharsAsLong(final C context, final ContextCharBufferToLongFunction<C> applyChars) {
    return parseNumber(context, applyChars, parseNumber());
  }

  abstract <C> long parseNumber(final C context,
                                final ContextCharBufferToLongFunction<C> applyChars,
                                final int len);
}
