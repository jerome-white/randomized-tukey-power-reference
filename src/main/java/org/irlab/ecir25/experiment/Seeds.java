package org.irlab.ecir25.experiment;

import java.nio.charset.StandardCharsets;

/**
 * Seeds derived from a base seed and the parts that name a simulation.
 *
 * Each part is folded into the seed with SplitMix64's finalizer, so seeds
 * that differ in any part are unrelated. Strings are folded byte by byte
 * (UTF-8), so a seed does not depend on the JVM's string hashing.
 */
public final class Seeds {

  private Seeds() {
  }

  /** SplitMix64's finalizer: a bijection on 64 bits that mixes all bits. */
  static long mix(long z) {
    z = (z ^ (z >>> 30)) * 0xbf58476d1ce4e5b9L;
    z = (z ^ (z >>> 27)) * 0x94d049bb133111ebL;
    return z ^ (z >>> 31);
  }

  /** The seed for the given parts, starting from a base seed. */
  public static long derive(long seed, Object... parts) {
    long z = mix(seed);
    for (Object part : parts) {
      if (part instanceof Number) {
        z = mix(z ^ ((Number) part).longValue());
      } else {
        for (byte b : String.valueOf(part).getBytes(StandardCharsets.UTF_8)) {
          z = mix(z ^ b);
        }
      }
      z = mix(z + 0x9e3779b97f4a7c15L);
    }
    return z;
  }
}
