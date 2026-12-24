package systems.comodal.jsoniter;

import org.junit.jupiter.api.Test;

import java.io.IOException;
import java.net.URISyntaxException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.time.format.DateTimeParseException;
import java.util.HexFormat;

import static java.lang.Double.doubleToLongBits;
import static org.junit.jupiter.api.Assertions.*;

/// Reads the promoted fuzz findings, the `regression-*` seeds, from the corpus
/// itself. The generated seed replay runs each seed through its harness, and a
/// harness accepts a rejection, so a seed edited or minimized until it no longer
/// shows its finding still replays green; and only the library as it was before
/// the fix can tell such an input from the original. So each seed is held to the
/// bytes it was promoted with, and each test asserts the fixed behaviour on them.
/// The regression test a test names covers the finding's whole family of inputs.
final class TestFuzzRegressionSeeds {

  /// A digest that no longer matches means the seed was edited. Before updating
  /// it, run the new bytes against the commit before the fix the test names, and
  /// keep them only if they still fail there.
  private static byte[] seed(final String name, final String sha256) {
    final var url = TestFuzzRegressionSeeds.class.getResource("/fuzz/" + name);
    assertNotNull(url, "missing from the seed corpus: " + name);
    try {
      final byte[] seed = Files.readAllBytes(Path.of(url.toURI()));
      final byte[] digest = MessageDigest.getInstance("SHA-256").digest(seed);
      assertEquals(sha256, HexFormat.of().formatHex(digest), name + " is not the input it was promoted with");
      return seed;
    } catch (final URISyntaxException | IOException | NoSuchAlgorithmException e) {
      throw new AssertionError(e);
    }
  }

  /// [TestString#test_invalid_hex_escape_digits], fixed in fa0c8dc.
  @Test
  void test_invalid_hex_escape_seed_is_rejected_at_its_hex_value() {
    final byte[] seed = seed(
        "json/regression-invalid-hex-escape",
        "fb9f592308f31c0ce0b10440e463bc16ae7fc402e060db4edbb721e0e1014d3f"
    );
    final var hex = JsonIterator.parse(seed).skipUntil("hex");
    assertNotNull(hex, "no hex field");
    assertThrows(JsonException.class, hex::readString);
  }

  /// [TestDouble#test_space_terminates_number_token], fixed in fa0c8dc.
  @Test
  void test_space_window_seed_reads_the_token_before_its_space() {
    final byte[] seed = seed(
        "double/regression-space-window",
        "46ece2e2de6cd9c42946626ad0709d0c2d9f8883674e89a979dfe3bd49e117c0"
    );
    final var token = "9007199254740993993";
    assertEquals(token, JsonIterator.parse(seed).readNumberAsString());
    final long expected = doubleToLongBits(Double.parseDouble(token));
    assertEquals(expected, doubleToLongBits(JsonIterator.parse(seed).readDouble()));
    // the finding was the char source's, whose token window lost the leading digit
    final char[] chars = new char[seed.length];
    for (int i = 0; i < seed.length; ++i) {
      chars[i] = (char) (seed[i] & 0xff);
    }
    assertEquals(expected, doubleToLongBits(JsonIterator.parse(chars).readDouble()));
  }

  /// [TestMultiByteScanEdges#test_lead_byte_cannot_swallow_the_closing_quote], fixed in a4e4eda.
  @Test
  void test_quote_swallow_seed_is_rejected_on_read_and_on_skip() {
    final byte[] seed = seed(
        "json/regression-utf8-quote-swallow",
        "73249a80c56871988bd385c724b6a559810761c7ecfc0809028583c024a513f7"
    );
    assertThrows(JsonException.class, () -> JsonIterator.parse(seed).readList(JsonIterator::readString));
    assertThrows(JsonException.class, () -> JsonIterator.parse(seed).skip());
  }

  /// [TestFieldMatcher#test_question_mark_does_not_match_an_unpaired_surrogate], fixed in
  /// the commit that added this seed.
  @Test
  void test_unpaired_surrogate_seed_does_not_match_a_question_mark() {
    final byte[] seed = seed(
        "json/regression-unpaired-surrogate-name",
        "87492487d9849ebeb956b38f62bac51c8e1de46588a6d200a8dde4eeae10165f"
    );
    final var matcher = FieldMatcher.of("?");
    final var ji = JsonIterator.parse(seed);
    assertTrue(ji.readArray());
    assertEquals(-1, ji.matchString(matcher));
    assertEquals("\uD83D", JsonIterator.parse(seed).readList(JsonIterator::readString).getFirst());
  }

  /// [TestInstant#testTruncatedInstants], fixed in fa0c8dc.
  @Test
  void test_rfc_no_zone_seed_is_rejected_as_a_date() {
    final byte[] seed = seed(
        "instant/regression-rfc-no-zone",
        "2e0c49012f2e4e8b2f6c592feca25ff2114cb8d2748cda3161c5c2c395b6a0a5"
    );
    assertThrows(DateTimeParseException.class, () -> JsonIterator.parse(seed).readDateTime());
  }
}
