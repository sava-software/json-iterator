package systems.comodal.jsoniter;

import java.io.IOException;
import java.io.InputStream;
import java.io.UncheckedIOException;
import java.math.BigDecimal;
import java.math.BigInteger;
import java.math.RoundingMode;
import java.time.Instant;
import java.util.*;
import java.util.function.BiFunction;
import java.util.function.Function;
import java.util.function.Supplier;

public interface JsonIterator {

  static JsonIterator parse(final byte[] buf) {
    return new BytesJsonIterator(buf, 0, buf.length);
  }

  static JsonIterator parse(final byte[] buf, final int charBufferLength) {
    return new BytesJsonIterator(buf, 0, buf.length, charBufferLength);
  }

  static JsonIterator parse(final byte[] buf, final int head, final int tail) {
    return new BytesJsonIterator(buf, head, tail);
  }

  static JsonIterator parse(final byte[] buf, final int head, final int tail, final int charBufferLength) {
    return new BytesJsonIterator(buf, head, tail, charBufferLength);
  }

  static JsonIterator parse(final char[] buf) {
    return new CharsJsonIterator(buf, 0, buf.length);
  }

  static JsonIterator parse(final char[] buf, final int head, final int tail) {
    return new CharsJsonIterator(buf, head, tail);
  }

  static JsonIterator parse(final String field) {
    return parse(field.getBytes());
  }

  static JsonIterator parse(final String field, final int charBufferLength) {
    return parse(field.getBytes(), charBufferLength);
  }

  /// Reads the stream to EOF, closes it, and iterates over the resulting `byte[]`.
  private static byte[] readFully(final InputStream in) {
    try (in) {
      return in.readAllBytes();
    } catch (final IOException e) {
      throw new UncheckedIOException(e);
    }
  }

  static JsonIterator parse(final InputStream in) {
    return parse(readFully(in));
  }

  static boolean fieldEquals(final String field, final char[] buf) {
    return fieldEquals(field, buf, 0, buf.length);
  }

  static boolean fieldEquals(final String field, final char[] buf, final int len) {
    return fieldEquals(field, buf, 0, len);
  }

  static boolean fieldEquals(final String field, final char[] buf, final int offset, final int len) {
    if (field.length() != len) {
      return false;
    }
    for (int i = 0, j = offset; i < len; i++, j++) {
      if (field.charAt(i) != buf[j]) {
        return false;
      }
    }
    return true;
  }

  static boolean fieldStartsWith(final String field, final char[] buf, final int offset, final int len) {
    final int to = field.length();
    if (to > len) {
      return false;
    }
    for (int i = 0, j = offset; i < to; i++, j++) {
      if (field.charAt(i) != buf[j]) {
        return false;
      }
    }
    return true;
  }

  static boolean fieldEqualsIgnoreCase(final String field, final char[] buf) {
    return fieldEqualsIgnoreCase(field, buf, 0, buf.length);
  }

  static boolean fieldEqualsIgnoreCase(final String field, final char[] buf, final int len) {
    return fieldEqualsIgnoreCase(field, buf, 0, len);
  }

  static boolean fieldEqualsIgnoreCase(final String field, final char[] buf, final int offset, final int len) {
    if (field.length() != len) {
      return false;
    }
    for (int i = 0, j = offset, c, d; i < len; i++, j++) {
      c = field.charAt(i);
      d = buf[j];
      if (c != d
          && Character.toLowerCase(c) != d
          && Character.toUpperCase(c) != d) {
        return false;
      }
    }
    return true;
  }

  static boolean fieldStartsWithIgnoreCase(final String field, final char[] buf, final int offset, final int len) {
    final int to = field.length();
    if (to > len) {
      return false;
    }
    for (int i = 0, j = offset, c, d; i < to; i++, j++) {
      c = field.charAt(i);
      d = buf[j];
      if (c != d
          && Character.toLowerCase(c) != d
          && Character.toUpperCase(c) != d) {
        return false;
      }
    }
    return true;
  }

  static boolean fieldEndsWith(final String field, final char[] buf, final int offset, final int len) {
    int i = field.length();
    if (i > len) {
      return false;
    }
    for (int j = offset + len; --i >= 0; ) {
      if (field.charAt(i) != buf[--j]) {
        return false;
      }
    }
    return true;
  }

  static boolean fieldEndsWithIgnoreCase(final String field, final char[] buf, final int offset, final int len) {
    int i = field.length();
    if (i > len) {
      return false;
    }
    for (int j = offset + len, c, d; --i >= 0; ) {
      c = field.charAt(i);
      d = buf[--j];
      if (c != d
          && Character.toLowerCase(c) != d
          && Character.toUpperCase(c) != d) {
        return false;
      }
    }
    return true;
  }

  JsonIterator reset(final int mark);

  JsonIterator reset(final byte[] buf);

  JsonIterator reset(final byte[] buf, final int head, final int tail);

  JsonIterator reset(final char[] buf);

  JsonIterator reset(final char[] buf, final int head, final int tail);

  /// Reads the stream to EOF, closes it, and iterates over the resulting `byte[]`.
  JsonIterator reset(final InputStream in);

  /// Diagnostic description of the current parse position for embedding in
  /// application-thrown exceptions: the offset plus a windowed excerpt of the
  /// surrounding JSON with `»` marking the position, in the same format as
  /// [JsonException#context()].
  String currentBuffer();

  // Object Field & Navigation Methods

  int mark();

  ValueType whatIsNext();

  boolean readArray();

  /// Reads each array element with `parser` and adds it to `collection`.
  /// A JSON `null` value reads as an empty array, consistent with
  /// [#readArray()]; callers that must distinguish `null` should guard with
  /// [#notNull()]:
  ///
  /// ```java
  /// this.entries = ji.notNull() ? ji.readList(Entry::parse) : null;
  /// ```
  default <T, C extends Collection<? super T>> C readCollection(final C collection,
                                                                final Function<JsonIterator, T> parser) {
    while (readArray()) {
      collection.add(parser.apply(this));
    }
    return collection;
  }

  /// Reads an array into a [List], one element per `parser` application, e.g.
  /// `ji.readList(JsonIterator::readString)`. A JSON `null` value reads as an
  /// empty list; see [#readCollection(Collection, Function)].
  default <T> List<T> readList(final Function<JsonIterator, T> parser) {
    return readCollection(new ArrayList<>(), parser);
  }

  /// [#readList(Function)] with a sized backing [ArrayList] for
  /// known-cardinality arrays.
  default <T> List<T> readList(final int initialCapacity, final Function<JsonIterator, T> parser) {
    return readCollection(new ArrayList<>(initialCapacity), parser);
  }

  /// Reads an array of numbers into an `int[]`. A JSON `null` value reads as
  /// an empty array, consistent with [#readArray()].
  default int[] readIntArray() {
    return readIntArray(8);
  }

  /// [#readIntArray()] with a sized initial array: when `initialLength`
  /// matches the element count, the array is filled and returned with no
  /// grow or trim copies. The result is always trimmed to the number of
  /// elements read; an empty or `null` array returns a shared empty array
  /// without allocating.
  default int[] readIntArray(final int initialLength) {
    if (readArray()) {
      int[] array = new int[initialLength];
      int i = 0;
      do {
        if (i == array.length) {
          array = Arrays.copyOf(array, Math.max(i << 1, 8));
        }
        array[i++] = readInt();
      } while (readArray());
      return i == array.length ? array : Arrays.copyOf(array, i);
    } else {
      return EmptyArrays.INTS;
    }
  }

  /// Reads an array of numbers into a `long[]`. A JSON `null` value reads as
  /// an empty array, consistent with [#readArray()].
  default long[] readLongArray() {
    return readLongArray(8);
  }

  /// [#readLongArray()] with a sized initial array: when `initialLength`
  /// matches the element count, the array is filled and returned with no
  /// grow or trim copies. The result is always trimmed to the number of
  /// elements read; an empty or `null` array returns a shared empty array
  /// without allocating.
  default long[] readLongArray(final int initialLength) {
    if (readArray()) {
      long[] array = new long[initialLength];
      int i = 0;
      do {
        if (i == array.length) {
          array = Arrays.copyOf(array, Math.max(i << 1, 8));
        }
        array[i++] = readLong();
      } while (readArray());
      return i == array.length ? array : Arrays.copyOf(array, i);
    } else {
      return EmptyArrays.LONGS;
    }
  }

  /// Reads an array of numbers into a `byte[]`, narrowing each element via
  /// [#readInt()] — values outside the byte range are truncated, not
  /// validated. A JSON `null` value reads as an empty array, consistent with
  /// [#readArray()]. Distinct from [#decodeBase64String()], which reads a
  /// base64 string value.
  default byte[] readByteArray() {
    return readByteArray(8);
  }

  /// [#readByteArray()] with a sized initial array: when `initialLength`
  /// matches the element count, the array is filled and returned with no
  /// grow or trim copies. The result is always trimmed to the number of
  /// elements read; an empty or `null` array returns a shared empty array
  /// without allocating. For fixed-size targets see [#readByteArray(byte[])].
  default byte[] readByteArray(final int initialLength) {
    if (readArray()) {
      byte[] array = new byte[initialLength];
      int i = 0;
      do {
        if (i == array.length) {
          array = Arrays.copyOf(array, Math.max(i << 1, 8));
        }
        array[i++] = (byte) readInt();
      } while (readArray());
      return i == array.length ? array : Arrays.copyOf(array, i);
    } else {
      return EmptyArrays.BYTES;
    }
  }

  /// Fills `into` from an array of numbers, narrowing each element via
  /// [#readInt()], and returns the number of elements read — for fixed-size
  /// targets such as 32-byte keys. Elements beyond `into.length` throw
  /// [ArrayIndexOutOfBoundsException] with the iterator mid-array.
  default int readByteArray(final byte[] into) {
    int i = 0;
    while (readArray()) {
      into[i++] = (byte) readInt();
    }
    return i;
  }

  /// Reads each object field as a map entry: the key is parsed from the field
  /// name span and passed to `valueParser` along with this iterator, so value
  /// factories that carry their key map directly, e.g., a
  /// `static Entry parse(Key key, JsonIterator ji)` factory as
  /// `ji.readMap(KEY_PARSER, Entry::parse)`. For String keys, `String::new`
  /// is a [CharBufferFunction].
  ///
  /// A JSON `null` value reads as an empty map, consistent with [#readArray()]
  /// and [#testObject(Object, ContextFieldBufferPredicate)]; callers that must
  /// distinguish `null` should guard with [#notNull()]. Duplicate field names
  /// follow [Map#put] semantics: the last entry wins.
  default <K, V, M extends Map<? super K, ? super V>> M readMap(final M map,
                                                                final CharBufferFunction<K> keyParser,
                                                                final BiFunction<K, JsonIterator, V> valueParser) {
    return testObject(map, (m, buf, offset, len, ji) -> {
          final var key = keyParser.apply(buf, offset, len);
          m.put(key, valueParser.apply(key, ji));
          return true;
        }
    );
  }

  /// [HashMap] convenience over
  /// [#readMap(Map, CharBufferFunction, BiFunction)].
  default <K, V> Map<K, V> readMap(final CharBufferFunction<K> keyParser,
                                   final BiFunction<K, JsonIterator, V> valueParser) {
    return readMap(new HashMap<>(), keyParser, valueParser);
  }

  /// [#readMap(CharBufferFunction, BiFunction)] with the [HashMap] sized for
  /// `expectedSize` entries, for known-cardinality objects.
  default <K, V> Map<K, V> readMap(final int expectedSize,
                                   final CharBufferFunction<K> keyParser,
                                   final BiFunction<K, JsonIterator, V> valueParser) {
    return readMap(HashMap.newHashMap(expectedSize), keyParser, valueParser);
  }

  /// Reads an array of values into a map, each keyed by `keyExtractor`
  /// applied to the parsed value, e.g.
  /// `ji.readMap(JsonIterator::readString, String::length)` — typically the
  /// value's parse factory paired with the accessor of its identifying field.
  ///
  /// A JSON `null` value reads as an empty map, consistent with
  /// [#readArray()]; callers that must distinguish `null` should guard with
  /// [#notNull()]. Duplicate keys follow [Map#put] semantics: the last
  /// element wins.
  default <K, V, M extends Map<? super K, ? super V>> M readMap(final M map,
                                                                final Function<JsonIterator, V> valueParser,
                                                                final Function<V, K> keyExtractor) {
    while (readArray()) {
      final var value = valueParser.apply(this);
      map.put(keyExtractor.apply(value), value);
    }
    return map;
  }

  /// [HashMap] convenience over [#readMap(Map, Function, Function)].
  default <K, V> Map<K, V> readMap(final Function<JsonIterator, V> valueParser,
                                   final Function<V, K> keyExtractor) {
    return readMap(new HashMap<>(), valueParser, keyExtractor);
  }

  /// [#readMap(Function, Function)] with the [HashMap] sized for
  /// `expectedSize` entries, for known-cardinality arrays.
  default <K, V> Map<K, V> readMap(final int expectedSize,
                                   final Function<JsonIterator, V> valueParser,
                                   final Function<V, K> keyExtractor) {
    return readMap(HashMap.newHashMap(expectedSize), valueParser, keyExtractor);
  }

  JsonIterator openArray();

  JsonIterator continueArray();

  JsonIterator closeArray();

  JsonIterator skipObjField();

  JsonIterator skipUntil(final String field);

  JsonIterator closeObj();

  // Value Methods

  JsonIterator skip();

  default JsonIterator skipRestOfObject() {
    while (skipObjField() != null) {
      skip();
    }
    return this;
  }

  default JsonIterator skipRestOfArray() {
    while (readArray()) {
      skip();
    }
    return this;
  }

  /// Advances the iterator if the next item is `null` and returns true.
  /// Otherwise, stays in place and returns false.
  ///
  /// @return true if value was `null`.
  boolean readNull();

  /// Inverse of [#readNull()], for guarding a read against a `null` value:
  ///
  /// Advances the iterator if the next item is `null` and returns false.
  /// Otherwise, stays in place and returns true.
  ///
  /// @return true if a value other than `null` is next.
  default boolean notNull() {
    return !readNull();
  }

  /// Returns `null` after consuming a JSON `null`; otherwise applies `reader`
  /// to this iterator, e.g. `ji.readOrNull(Entry::parse)`.
  default <T> T readOrNull(final Function<JsonIterator, T> reader) {
    return notNull() ? reader.apply(this) : null;
  }

  /// Type-tolerant [#readOrNull(Function)]: applies `reader` only if the next
  /// value is of the expected type; otherwise — JSON `null` included — skips
  /// the value and returns `null`. For sources that substitute a `null`,
  /// placeholder, or mistyped value where a specific type is expected, e.g.
  /// `ji.readOrNull(ValueType.STRING, JsonIterator::decodeBase64String)` or
  /// element-wise `ji.readList(j -> j.readOrNull(ValueType.OBJECT, Entry::parse))`.
  default <T> T readOrNull(final ValueType type, final Function<JsonIterator, T> reader) {
    if (whatIsNext() == type) {
      return reader.apply(this);
    } else {
      skip();
      return null;
    }
  }

  /// Primitive analog of [#readOrNull(ValueType, Function)]: reads the next
  /// value with [#readLong()] if it is a JSON number; otherwise — JSON `null`
  /// included — skips the value and returns `other`. Collapses the
  /// [#whatIsNext()] guard for tolerating bad data:
  ///
  /// ```java
  /// featureSet = ji.readLongOr(-1L);
  /// ```
  ///
  /// Note the type check is strict: a number quoted as a string skips to
  /// `other`; use [#readNumberOrNumberString()] to accept both forms.
  default long readLongOr(final long other) {
    if (whatIsNext() == ValueType.NUMBER) {
      return readLong();
    } else {
      skip();
      return other;
    }
  }

  /// [#readInt()] variant of [#readLongOr(long)].
  default int readIntOr(final int other) {
    if (whatIsNext() == ValueType.NUMBER) {
      return readInt();
    } else {
      skip();
      return other;
    }
  }

  /// [#readShort()] variant of [#readLongOr(long)].
  default short readShortOr(final short other) {
    if (whatIsNext() == ValueType.NUMBER) {
      return readShort();
    } else {
      skip();
      return other;
    }
  }

  /// [#readDouble()] variant of [#readLongOr(long)].
  default double readDoubleOr(final double other) {
    if (whatIsNext() == ValueType.NUMBER) {
      return readDouble();
    } else {
      skip();
      return other;
    }
  }

  /// [#readFloat()] variant of [#readLongOr(long)].
  default float readFloatOr(final float other) {
    if (whatIsNext() == ValueType.NUMBER) {
      return readFloat();
    } else {
      skip();
      return other;
    }
  }

  /// [#readBoolean()] variant of [#readLongOr(long)], guarded on
  /// [ValueType#BOOLEAN].
  default boolean readBooleanOr(final boolean other) {
    if (whatIsNext() == ValueType.BOOLEAN) {
      return readBoolean();
    } else {
      skip();
      return other;
    }
  }

  String readString();

  byte[] decodeBase64String();

  String readNumberAsString();

  String readNumberOrNumberString();

  boolean readBoolean();

  short readShort();

  int readInt();

  long readLong();

  float readFloat();

  double readDouble();

  BigDecimal readBigDecimal();

  /// Reads like [#readBigDecimal()], without the `0`s at the end of the fraction
  /// as written: `123.4500` reads as `123.45` and `123.000` as `123`. They are
  /// dropped from the text before it is converted, so they are never converted.
  /// A number written with an exponent, or without a decimal point, is read as
  /// written: `1.50e10` reads as `1.50E+10` and `1200` as `1200`. Call
  /// [BigDecimal#stripTrailingZeros()] on the result to drop those zeros too.
  BigDecimal readBigDecimalDropZeroes();

  /// Reads a number, or a string holding just a number, as a fixed-point `long`:
  /// the value times 10^`scale`, with any digits past that cut off toward zero.
  /// The same as [#readUnscaledAsLong(int, RoundingMode)] with [RoundingMode#DOWN].
  long readUnscaledAsLong(final int scale);

  /// Reads a number, or a string holding just a number, as a fixed-point `long`:
  /// the value times 10^`scale`, rounded to a whole number with `roundingMode`. At
  /// scale 2, `123.456` reads as `12345` with `DOWN` and as `12346` with `HALF_UP`.
  /// Inside a string, the number must be written out, without escape sequences,
  /// and only whitespace may surround it.
  ///
  /// @throws IllegalArgumentException if `scale` is negative, before anything is
  /// read
  /// @throws JsonException if the value is not a number or a string holding one,
  /// if the result does not fit in a `long`, or if `roundingMode` is
  /// `UNNECESSARY` and the value needs more decimal places than `scale`
  long readUnscaledAsLong(final int scale, final RoundingMode roundingMode);

  BigInteger readBigInteger();

  /// Parses ISO-like or RFC-1123 formats such as:
  /// - `YYYY*MM*DD*HH*MM*SS.?\d{0,9}Z?`
  /// - `YYYY*MM*DD*HH*MM*SS[+-]HH*MM`
  /// - `Fri, 04 Oct 2019 16:06:36 GMT`
  /// - `Fri, 04 Oct 2019 16:06:36 +0200`
  ///
  /// For the ISO-like forms, `*` may be any single separator character —
  /// separators are not validated — and UTC is assumed if no offset is
  /// provided. For the RFC-1123 form, the day must be two digits (unlike
  /// [java.time.format.DateTimeFormatter#RFC_1123_DATE_TIME], `04`, never
  /// `4`), the day-of-week prefix is not validated against the date, `GMT`
  /// is computed directly, and any other zone is resolved via
  /// [java.time.ZoneId#of(String)].
  ///
  /// Field values are used arithmetically without range validation, unless an
  /// RFC-1123 date has a zone other than `GMT`. In the ISO-like forms, whatever
  /// follows `Z` or the minutes of an offset is ignored. [#readInstant()] checks both.
  ///
  /// @return the parsed Instant, or null if the value is null or an empty string
  /// @throws java.time.DateTimeException on any other unexpected character or length
  Instant readDateTime();

  /// Strict counterpart of [#readDateTime()]: reads exactly the text that
  /// [java.time.Instant#parse(CharSequence)] or
  /// [java.time.format.DateTimeFormatter#RFC_1123_DATE_TIME] accepts, to the same value.
  ///
  /// The running JDK decides, so a newer one may accept more. Unlike
  /// [#readDateTime()], text without an offset is rejected.
  ///
  /// @return the parsed Instant, or null if the value is null
  /// @throws java.time.format.DateTimeParseException if the text is neither, the empty string included
  Instant readInstant();

  // IOC Field Value Methods

  /// Construct an Object of type R directly from the `char[]` representing the next String value.
  ///
  /// The function is not called for null values, instead null is directly returned.
  ///
  /// @param applyChars This array buffer is reused throughout the life of this iterator.
  /// @param <R>        Resulting Object Type.
  /// @return Object constructed from applyChars.
  <R> R applyChars(final CharBufferFunction<R> applyChars);

  <C, R> R applyChars(final C context, final ContextCharBufferFunction<C, R> applyChars);

  <R> R applyNumberChars(final CharBufferFunction<R> applyChars);

  <C, R> R applyNumberChars(final C context, final ContextCharBufferFunction<C, R> applyChars);

  int applyCharsAsInt(final CharBufferToIntFunction applyChars);

  <C> int applyCharsAsInt(final C context, final ContextCharBufferToIntFunction<C> applyChars);

  int applyNumberCharsAsInt(final CharBufferToIntFunction applyChars);

  <C> int applyNumberCharsAsInt(final C context, final ContextCharBufferToIntFunction<C> applyChars);

  long applyCharsAsLong(final CharBufferToLongFunction applyChars);

  <C> long applyCharsAsLong(final C context, final ContextCharBufferToLongFunction<C> applyChars);

  long applyNumberCharsAsLong(final CharBufferToLongFunction applyChars);

  <C> long applyNumberCharsAsLong(final C context, final ContextCharBufferToLongFunction<C> applyChars);

  boolean testChars(final CharBufferPredicate testChars);

  <C> boolean testChars(final C context, final ContextCharBufferPredicate<C> testChars);

  void consumeChars(final CharBufferConsumer testChars);

  <C> void consumeChars(final C context, final ContextCharBufferConsumer<C> testChars);

  // IOC Field Methods

  <C, R> R applyObject(final C context, final ContextFieldBufferFunction<C, R> fieldBufferFunction);

  <R> R applyObject(final FieldBufferFunction<R> fieldBufferFunction);

  <C> C testObject(final C context, final ContextFieldBufferPredicate<C> fieldBufferFunction);

  void testObject(final FieldBufferPredicate fieldBufferFunction);

  /// [FieldMatcher]-driven variants: each field name is resolved to its
  /// index in the matcher's declared order (-1 if unknown) with a single
  /// O(1) lookup, replacing sequential fieldEquals chains.
  void testObject(final FieldMatcher matcher, final FieldIndexPredicate fieldPredicate);

  <C> C testObject(final C context, final FieldMatcher matcher, final ContextFieldIndexPredicate<C> fieldPredicate);

  /// Masked matcher variant: the predicate threads a bitmask of seen field
  /// indices and returns [ContextFieldIndexMaskedPredicate#BREAK_OUT] to stop
  /// once every wanted field has been captured, skipping the rest of the
  /// object.
  <C> C testObject(final C context,
                   final FieldMatcher matcher,
                   final ContextFieldIndexMaskedPredicate<C> fieldPredicate);

  /// Collapses the parse-and-finish triad — construct a stateful parser,
  /// [#testObject(FieldBufferPredicate)] it over the object, finish it into
  /// the result. A parser declaring `implements FieldBufferPredicate,
  /// Supplier<Entry>` parses with:
  ///
  /// ```java
  /// return ji.parseObject(new Parser());
  /// ```
  default <R, P extends FieldBufferPredicate & Supplier<R>> R parseObject(final P parser) {
    testObject(parser);
    return parser.get();
  }

  /// [#parseObject(FieldBufferPredicate)] over the
  /// [#testObject(FieldMatcher, FieldIndexPredicate)] index-dispatch form.
  default <R, P extends FieldIndexPredicate & Supplier<R>> R parseObject(final FieldMatcher matcher, final P parser) {
    testObject(matcher, parser);
    return parser.get();
  }

  /// [#parseObject(FieldBufferPredicate)] with an explicit finisher, for
  /// parsers whose finishing method is named differently or takes arguments:
  ///
  /// ```java
  /// return ji.parseObject(new Parser(), parser -> parser.create(context));
  /// ```
  default <P extends FieldBufferPredicate, R> R parseObject(final P parser, final Function<P, R> finisher) {
    testObject(parser);
    return finisher.apply(parser);
  }

  /// [#parseObject(FieldBufferPredicate, Function)] over the
  /// [#testObject(FieldMatcher, FieldIndexPredicate)] index-dispatch form.
  default <P extends FieldIndexPredicate, R> R parseObject(final FieldMatcher matcher,
                                                           final P parser,
                                                           final Function<P, R> finisher) {
    testObject(matcher, parser);
    return finisher.apply(parser);
  }

  /// Reads the next string value and resolves it through the matcher on the
  /// same zero-copy fast path as field-name dispatch — for enum values and
  /// string discriminators. Returns -1 for an unrecognized value or JSON
  /// null; callers needing the unrecognized text should instead resolve via
  /// [FieldMatcher#match] inside an [#applyChars] callback.
  int matchString(final FieldMatcher matcher);

  /// Strict [#matchString(FieldMatcher)] for discriminator dispatch: an
  /// unrecognized value — JSON `null` included — throws [JsonException]
  /// naming the value, instead of returning -1. For tagged-union parsing
  /// where every value must resolve:
  ///
  /// ```java
  /// return switch (ji.skipObjField().matchStringOrThrow(KINDS)) {
  ///   case 0 -> FixedCountNode.parse(ji);
  ///   ...
  /// };
  /// ```
  int matchStringOrThrow(final FieldMatcher matcher);
}
