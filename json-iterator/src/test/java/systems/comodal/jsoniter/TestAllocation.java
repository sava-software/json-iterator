package systems.comodal.jsoniter;

import com.sun.management.ThreadMXBean;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;

import java.lang.management.ManagementFactory;
import java.math.BigDecimal;
import java.nio.charset.StandardCharsets;
import java.time.Instant;

import static org.junit.jupiter.api.Assertions.*;
import static org.junit.jupiter.api.Assumptions.assumeTrue;

/// Asserts the allocation guarantees the sized readers exist for. PIT cannot
/// distinguish a grow-always or trim-always mutant behaviorally — the result
/// arrays are equal — so those properties are locked here through the
/// thread-allocation counter instead.
final class TestAllocation {

  private static final ThreadMXBean THREADS = (ThreadMXBean) ManagementFactory.getThreadMXBean();

  // Volatile stores make measured results escape; reading only a length, or
  // discarding a result, can let the JIT eliminate the allocation under test.
  private static volatile Object referenceSink;
  private static volatile long primitiveSink;

  @BeforeAll
  static void requireAllocationCounters() {
    assumeTrue(THREADS.isThreadAllocatedMemorySupported());
    if (!THREADS.isThreadAllocatedMemoryEnabled()) {
      THREADS.setThreadAllocatedMemoryEnabled(true);
    }
  }

  /// Minimum allocation over repeated runs: the floor discards runs where
  /// JIT or GC machinery happened to allocate on this thread.
  private static long minAllocated(final Runnable op) {
    try {
      op.run(); // lazy-init and warmup outside the measurement
      long min = Long.MAX_VALUE;
      for (int i = 0; i < 32; ++i) {
        final long before = THREADS.getCurrentThreadAllocatedBytes();
        op.run();
        final long allocated = THREADS.getCurrentThreadAllocatedBytes() - before;
        if (allocated < min) {
          min = allocated;
        }
      }
      return min;
    } finally {
      // Do not retain one test's buffers across later tests or PIT mutants.
      referenceSink = null;
      primitiveSink = 0;
    }
  }

  @Test
  void test_empty_and_null_array_reads_allocate_nothing() {
    final byte[] empty = "[]".getBytes();
    final byte[] nul = "null".getBytes();
    final var ji = JsonIterator.parse(empty);
    assertEquals(0, minAllocated(() -> referenceSink = ji.reset(empty).readLongArray(8)));
    assertEquals(0, minAllocated(() -> referenceSink = ji.reset(nul).readLongArray(8)));
    assertEquals(0, minAllocated(() -> referenceSink = ji.reset(empty).readIntArray(8)));
    assertEquals(0, minAllocated(() -> referenceSink = ji.reset(nul).readIntArray(8)));
    assertEquals(0, minAllocated(() -> referenceSink = ji.reset(empty).readByteArray(8)));
    assertEquals(0, minAllocated(() -> referenceSink = ji.reset(nul).readByteArray(8)));
  }

  @Test
  void test_exact_sized_array_reads_allocate_only_the_result() {
    final byte[] json = "[1,2,3]".getBytes();
    final var ji = JsonIterator.parse(json);
    // each bound admits exactly one array of the element type (header + data,
    // padded); any grow or trim copy at least doubles it
    final long longs = minAllocated(() -> referenceSink = ji.reset(json).readLongArray(3));
    assertTrue(longs > 0 && longs <= 64, "long[3] read allocated " + longs + " bytes");
    final long ints = minAllocated(() -> referenceSink = ji.reset(json).readIntArray(3));
    assertTrue(ints > 0 && ints <= 48, "int[3] read allocated " + ints + " bytes");
    final long bytes = minAllocated(() -> referenceSink = ji.reset(json).readByteArray(3));
    assertTrue(bytes > 0 && bytes <= 32, "byte[3] read allocated " + bytes + " bytes");
  }

  /// Decoding from a small reusable buffer must complete within a bounded
  /// allocation budget. Correct doubling costs a few hundred bytes here.
  /// Growth is also capped by the document length: growing before the buffer
  /// fills can exhaust that cap and reject valid input, which this read must
  /// not do. The separate field-name test checks amortised growth over a
  /// sequence of reads.
  @Test
  void test_char_buffer_grows_amortised_not_per_character() {
    // supplementary chars exercise the surrogate-split grows, the ascii tail the
    // general append grow; both live on the multi-byte decode path
    final var text = "\uD83D\uDE00".repeat(18) + "a".repeat(18);
    final byte[] doc = ('"' + text + '"').getBytes(java.nio.charset.StandardCharsets.UTF_8);
    // correctness first: the bound below is only meaningful if the read is right
    assertEquals(text, JsonIterator.parse(doc, 2).readString());
    final long allocated = minAllocated(() -> referenceSink = JsonIterator.parse(doc, 2).readString());
    assertTrue(
        allocated > 0 && allocated <= 8192,
        "decoding " + text.length() + " chars from a 2-char buffer allocated " + allocated
            + " bytes; bounded doubling costs a few hundred"
    );
  }

  /// Field names decode through the ascii fast path's
  /// `charBuf = new char[Math.max(len, charBuf.length << 1)]`. Halving that
  /// shift is content-safe — `Math.max` still admits `len`, so every name still
  /// decodes — but it drops the doubling headroom, so charBuf is resized to
  /// exactly the length each time and a run of lengthening names reallocates on
  /// every one. Invisible within a single read, which is why this walks one
  /// object whose names grow 64..192: amortised growth reallocates three times,
  /// exact sizing on all 129. testObject is the right vehicle because the
  /// FieldBufferFunction contract allocates nothing per field, so the buffer
  /// growth is the only thing the counter can see.
  @Test
  void test_field_name_widening_keeps_doubling_headroom() {
    final var doc = new StringBuilder("{");
    for (int i = 0; i < 129; ++i) {
      doc.append(i == 0 ? "" : ",").append('"').append("a".repeat(64 + i)).append("\":0");
    }
    final byte[] json = doc.append('}').toString().getBytes(java.nio.charset.StandardCharsets.UTF_8);
    // correctness first: the bound below only means something if the names decode
    final int[] seen = {0};
    JsonIterator.parse(json).testObject((buf, offset, len, ji) -> {
      assertEquals(64 + seen[0]++, len);
      ji.skip();
      return true;
    });
    assertEquals(129, seen[0]);
    final long allocated = minAllocated(() -> {
      // fresh iterator per measurement, or charBuf is already at full size and
      // neither the correct nor the mutated sizing reallocates at all
      JsonIterator.parse(json, 8).testObject((buf, offset, len, ji) -> {
        // Publish every buffer, including those replaced by later growth.
        referenceSink = buf;
        ji.skip();
        return true;
      });
    });
    assertTrue(
        allocated > 0 && allocated <= 8192,
        "129 lengthening field names allocated " + allocated
            + " bytes; doubling headroom costs about 900, exact sizing about 33000"
    );
  }

  /// readBigDecimalDropZeroes drops the zeros at the end of a fraction from the
  /// text, so they are never converted. Converting them and stripping afterwards
  /// gives the same result, but allocates for every digit and takes time that
  /// grows with the square of their number. Any result object may be returned,
  /// so there is no lower bound.
  @Test
  void test_drop_zeroes_does_not_parse_the_dropped_zeros() {
    final byte[] json = ("1." + "0".repeat(20_000)).getBytes(StandardCharsets.US_ASCII);
    // a decode buffer that already fits, so only the result is allocated
    final var ji = JsonIterator.parse(json, json.length);
    assertEquals(BigDecimal.ONE, ji.reset(json).readBigDecimalDropZeroes());
    final long allocated = minAllocated(() -> referenceSink = ji.reset(json).readBigDecimalDropZeroes());
    assertTrue(
        allocated <= 1024,
        "reading 1. and 20,000 zeros allocated " + allocated
            + " bytes; the result alone is 40 bytes, converting every zero and stripping them about 800 KB"
    );

    // A number made only of zeros is zero, so nothing is converted at all.
    final byte[] zeros = ('"' + "0".repeat(20_000) + '"').getBytes(StandardCharsets.US_ASCII);
    final var zerosIterator = JsonIterator.parse(zeros, zeros.length);
    assertEquals(BigDecimal.ZERO, zerosIterator.reset(zeros).readBigDecimalDropZeroes());
    final long allocatedForZeros = minAllocated(() -> referenceSink = zerosIterator.reset(zeros).readBigDecimalDropZeroes());
    assertTrue(
        allocatedForZeros <= 1024,
        "reading a string of 20,000 zeros allocated " + allocatedForZeros
            + " bytes; converting them allocates for every digit"
    );
  }

  @Test
  void test_ordinary_doubles_and_floats_allocate_nothing() {
    // the last has the most digits the fast path takes
    for (final var number : new String[]{
        "0", "-1.5", "0.25", "909.909", "1234567.089",
        "1e5", "1E5", "-9.09e+10", "1.5e-9", "2e09", "2e90",
        "-1234567890.123456789"
    }) {
      for (final var json : new String[]{number, '"' + number + '"'}) {
        final byte[] bytes = json.getBytes(StandardCharsets.US_ASCII);
        final var bytesIterator = JsonIterator.parse(bytes);
        assertEquals(0, minAllocated(() -> primitiveSink = Double.doubleToRawLongBits(bytesIterator.reset(bytes).readDouble())), json);
        assertEquals(0, minAllocated(() -> primitiveSink = Float.floatToRawIntBits(bytesIterator.reset(bytes).readFloat())), json);
        final char[] chars = json.toCharArray();
        final var charsIterator = JsonIterator.parse(chars);
        assertEquals(0, minAllocated(() -> primitiveSink = Double.doubleToRawLongBits(charsIterator.reset(chars).readDouble())), json);
        assertEquals(0, minAllocated(() -> primitiveSink = Float.floatToRawIntBits(charsIterator.reset(chars).readFloat())), json);
      }
    }
  }

  @Test
  void test_the_usual_strict_dates_allocate_only_the_result() {
    // the first and last value of every field, and of the length of the text
    for (final var date : new String[]{
        "2019-10-04T16:06:36Z", "2019-10-04T16:06:36.5Z", "2019-10-04T16:06:36.123456789Z",
        "0000-01-01T00:00:00Z", "9999-12-31T23:59:59.999999999-17:59", "2024-02-29T00:00:00+00:00",
        "2023-02-28T09:10:11.000000001+17:59", "2000-02-29T20:19:18-00:30", "2023-04-30T01:02:03.25+01:00"
    }) {
      final byte[] bytes = ('"' + date + '"').getBytes(StandardCharsets.US_ASCII);
      final var bytesIterator = JsonIterator.parse(bytes);
      assertEquals(Instant.parse(date), bytesIterator.readInstant());
      assertOnlyAnInstant(date, minAllocated(() -> referenceSink = bytesIterator.reset(bytes).readInstant()));
      final char[] chars = ('"' + date + '"').toCharArray();
      final var charsIterator = JsonIterator.parse(chars);
      assertEquals(Instant.parse(date), charsIterator.readInstant());
      assertOnlyAnInstant(date, minAllocated(() -> referenceSink = charsIterator.reset(chars).readInstant()));
    }
  }

  private static void assertOnlyAnInstant(final String date, final long allocated) {
    assertTrue(allocated <= 32, "reading " + date + " allocated " + allocated + " bytes; an Instant takes 24");
  }

  @Test
  void test_matching_ascii_field_names_allocates_nothing() {
    // a bracket sits next to the backslash that ends the fast scan, the chars of the
    // long name OR to 0x7F, and the last name is too close to the end for a whole word
    final var matcher = FieldMatcher.of("ab", "computeUnitsConsumed", "abcdefghijkl", "x]y");
    final var json = "{\"abcdefghijkl\":3,\"ab\":1,\"computeUnitsConsumed\":4,\"x]y\":2}";
    final FieldIndexPredicate fields = (index, ji) -> {
      primitiveSink = index;
      ji.skip();
      return true;
    };
    final byte[] bytes = json.getBytes(StandardCharsets.US_ASCII);
    final var bytesIterator = JsonIterator.parse(bytes);
    assertEquals(0, minAllocated(() -> bytesIterator.reset(bytes).testObject(matcher, fields)));
    final char[] chars = json.toCharArray();
    final var charsIterator = JsonIterator.parse(chars);
    assertEquals(0, minAllocated(() -> charsIterator.reset(chars).testObject(matcher, fields)));
  }

  @Test
  void test_matching_compares_an_ascii_name_in_place() {
    // the last three chars do not fill a whole word before the document ends, so they are
    // read one at a time
    for (final var name : new String[]{"n".repeat(1_003), "n".repeat(1_002) + ']'}) {
      final var matcher = FieldMatcher.of(name);
      final byte[] json = ('"' + name + '"').getBytes(StandardCharsets.US_ASCII);
      assertEquals(0, JsonIterator.parse(json, 1).matchString(matcher));
      final long allocated = minAllocated(() -> primitiveSink = JsonIterator.parse(json, 1).matchString(matcher));
      assertTrue(
          allocated <= 256,
          "matching a 1,000 character name allocated " + allocated
              + " bytes; the iterator and its one-char buffer take about 64, a copy of the name 2,000"
      );
    }
  }

  @Test
  void test_skip_until_compares_the_name_in_place() {
    for (final var name : new String[]{"n".repeat(1_000), "\0" + "n".repeat(999)}) {
      final byte[] json = ("{\"" + name + "\":1}").getBytes(StandardCharsets.US_ASCII);
      // correctness first: the bound below only means something if the name is found
      assertEquals(1, JsonIterator.parse(json, 1).skipUntil(name).readInt());
      final long allocated = minAllocated(() -> referenceSink = JsonIterator.parse(json, 1).skipUntil(name));
      assertTrue(
          allocated <= 256,
          "finding a 1,000 character name allocated " + allocated
              + " bytes; the iterator and its one-char buffer take about 64, a copy of the name 2,000"
      );
    }
  }

  @Test
  void test_skip_until_does_not_copy_the_names_it_passes() {
    final var name = "n".repeat(1_000);
    // past the first difference an escape only has to be valid
    final var escaped = "{\"" + name + "\\n\":1}";
    final byte[] bytes = escaped.getBytes(StandardCharsets.US_ASCII);
    assertNull(JsonIterator.parse(bytes, 1).skipUntil("z"));
    assertPassedInPlace(minAllocated(() -> referenceSink = JsonIterator.parse(bytes, 1).skipUntil("z")));
    final char[] chars = escaped.toCharArray();
    assertNull(JsonIterator.parse(chars).skipUntil("z"));
    assertPassedInPlace(minAllocated(() -> referenceSink = JsonIterator.parse(chars).skipUntil("z")));

    // from chars, a name without escapes is compared where it is, even if the sought
    // name is longer than the rest of the document
    final char[] plain = ("{\"" + name + "\":1}").toCharArray();
    final var longer = name + "\":1}n";
    assertNull(JsonIterator.parse(plain).skipUntil(longer));
    assertPassedInPlace(minAllocated(() -> referenceSink = JsonIterator.parse(plain).skipUntil(longer)));
  }

  private static void assertPassedInPlace(final long allocated) {
    assertTrue(
        allocated <= 256,
        "passing a 1,000 character name allocated " + allocated
            + " bytes; the iterator takes about 64, a copy of the name 2,000"
    );
  }

  @Test
  void test_checked_quote_escaping_allocates_nothing_without_a_change() {
    for (final var str : new String[]{"n".repeat(4_096), "\\\"n".repeat(1_024)}) {
      assertSame(str, JIUtil.escapeQuotesChecked(str));
      assertEquals(0, minAllocated(() -> referenceSink = JIUtil.escapeQuotesChecked(str)));
      assertSame(str, JIUtil.escapeQuotesRemoveNewLinesChecked(str));
      assertEquals(0, minAllocated(() -> referenceSink = JIUtil.escapeQuotesRemoveNewLinesChecked(str)));
    }
  }

  @Test
  void test_guarded_primitive_reads_allocate_nothing() {
    final byte[] number = "42".getBytes();
    final byte[] string = "\"nope\"".getBytes();
    final var ji = JsonIterator.parse(number);
    assertEquals(0, minAllocated(() -> primitiveSink = ji.reset(number).readLongOr(-1L)));
    assertEquals(0, minAllocated(() -> primitiveSink = ji.reset(string).readLongOr(-1L)));
    assertEquals(0, minAllocated(() -> primitiveSink = ji.reset(number).readIntOr(-1)));
    assertEquals(0, minAllocated(() -> primitiveSink = ji.reset(string).readIntOr(-1)));
  }
}
