package org.opentripplanner.place.api;

import java.util.Locale;
import java.util.Objects;
import org.opentripplanner.street.api.search.ViaStopArrival;

/**
 * A stop of an access or egress which visits via locations on the way between the origin and the
 * stop, or between the stop and the destination. The arrival covers the whole way, including the
 * waiting at the via locations.
 */
public final class ViaNearbyStop extends NearbyStop {

  private final int numberOfViaLocationsVisited;

  private ViaNearbyStop(ViaStopArrival stopArrival) {
    super(stopArrival.stopId(), stopArrival.arrival().traversalDistance(), stopArrival.arrival());
    this.numberOfViaLocationsVisited = stopArrival.numberOfViaLocationsVisited();
  }

  public static ViaNearbyStop of(ViaStopArrival stopArrival) {
    return new ViaNearbyStop(stopArrival);
  }

  /**
   * The number of via locations visited, see {@link ViaStopArrival#numberOfViaLocationsVisited()}.
   */
  public int numberOfViaLocationsVisited() {
    return numberOfViaLocationsVisited;
  }

  @Override
  public boolean equals(Object o) {
    return (
      super.equals(o) &&
      numberOfViaLocationsVisited == ((ViaNearbyStop) o).numberOfViaLocationsVisited
    );
  }

  @Override
  public int hashCode() {
    return Objects.hash(super.hashCode(), numberOfViaLocationsVisited);
  }

  @Override
  public String toString() {
    return String.format(
      Locale.ROOT,
      "%s through %d via locations",
      super.toString(),
      numberOfViaLocationsVisited
    );
  }
}
