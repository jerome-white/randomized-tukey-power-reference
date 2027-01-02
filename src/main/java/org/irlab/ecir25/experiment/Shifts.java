package org.irlab.ecir25.experiment;

import java.util.Arrays;
import java.util.HashMap;
import java.util.Map;

/**
 * The systems' shift multipliers, and their names in the records (#7).
 *
 * A system with multiplier i has the run's curves with weights scaled by
 * 1 + i * es. By default the multipliers are the authors' consecutive
 * integers around 0 (SystemModel.java at e6bcc5c). The property
 * shifts.<m>, for example -Dshifts.5=-1,0,0,1,2, sets them for m systems;
 * its length must be m. Equal multipliers give equal systems, since they
 * draw from the same curves.
 */
final class Shifts {

  private Shifts() {
  }

  /** The authors' multipliers for m systems, in their order. */
  static int[] authors(int systems) {
    int posFitted = (systems / 2) + 1;
    int limit = systems - posFitted;
    int upperLimit;
    if (systems % 2 == 0) {
      upperLimit = limit + 1;
    } else {
      upperLimit = limit;
    }

    int[] shifts = new int[limit + upperLimit + 1];
    for (int i = -limit; i <= upperLimit; i++) {
      shifts[i + limit] = i;
    }
    return shifts;
  }

  /**
   * The multipliers for m systems: the property shifts.<m> if it is set,
   * the authors' otherwise. A property of another length than m is an
   * error.
   */
  static int[] forSystems(int systems) {
    String property = System.getProperty("shifts." + systems);
    if (property == null) {
      return authors(systems);
    }

    int[] shifts = Arrays.stream(property.split(","))
                         .map(String::trim)
                         .mapToInt(Integer::parseInt)
                         .toArray();
    if (shifts.length != systems) {
      throw new IllegalArgumentException(
          "shifts." + systems + " has " + shifts.length + " multipliers: " + property);
    }
    return shifts;
  }

  /**
   * Each system's name in the records: its multiplier, as the authors'
   * systems have always been named; a multiplier that repeats gets a copy
   * number from its second occurrence on, in order: 0, 0#2, 0#3. Without
   * repeats the names are the multipliers, as before.
   */
  static String[] names(int[] shifts) {
    Map<Integer, Integer> seen = new HashMap<>();
    String[] names = new String[shifts.length];
    for (int s = 0; s < shifts.length; s++) {
      int copy = seen.merge(shifts[s], 1, Integer::sum);
      names[s] = copy == 1 ? Integer.toString(shifts[s]) : shifts[s] + "#" + copy;
    }
    return names;
  }
}
