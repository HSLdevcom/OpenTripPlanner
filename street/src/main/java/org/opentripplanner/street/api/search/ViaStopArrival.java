package org.opentripplanner.street.api.search;

import java.util.Objects;
import org.opentripplanner.core.model.id.FeedScopedId;
import org.opentripplanner.street.api.path.VertexArrival;
import org.opentripplanner.utils.tostring.ToStringBuilder;

/// A stop reached through via locations, found by a [ViaAccessEgressSearch].
public final class ViaStopArrival {

  private final FeedScopedId stopId;
  private final VertexArrival arrival;
  private final int numberOfViaLocationsVisited;

  public ViaStopArrival(
    FeedScopedId stopId,
    VertexArrival arrival,
    int numberOfViaLocationsVisited
  ) {
    this.stopId = Objects.requireNonNull(stopId);
    this.arrival = Objects.requireNonNull(arrival);
    if (numberOfViaLocationsVisited < 1) {
      throw new IllegalArgumentException(
        "At least one via location must be visited: " + numberOfViaLocationsVisited
      );
    }
    this.numberOfViaLocationsVisited = numberOfViaLocationsVisited;
  }

  public FeedScopedId stopId() {
    return stopId;
  }

  /// The arrival at the end of the whole way in chronological order: from the origin through the
  /// via locations to the stop for an access, or from the stop through the via locations to the
  /// destination for an egress. Its duration includes the minimum wait time at the via locations,
  /// but its cost doesn't.
  public VertexArrival arrival() {
    return arrival;
  }

  /// The number of via locations visited, at least one. An access visits the first via locations of
  /// the request, an egress the last ones.
  public int numberOfViaLocationsVisited() {
    return numberOfViaLocationsVisited;
  }

  @Override
  public boolean equals(Object o) {
    if (this == o) {
      return true;
    }
    if (o == null || getClass() != o.getClass()) {
      return false;
    }
    ViaStopArrival that = (ViaStopArrival) o;
    return (
      numberOfViaLocationsVisited == that.numberOfViaLocationsVisited &&
      stopId.equals(that.stopId) &&
      arrival.equals(that.arrival)
    );
  }

  @Override
  public int hashCode() {
    return Objects.hash(stopId, arrival, numberOfViaLocationsVisited);
  }

  @Override
  public String toString() {
    return ToStringBuilder.of(ViaStopArrival.class)
      .addObj("stopId", stopId)
      .addNum("numberOfViaLocationsVisited", numberOfViaLocationsVisited)
      .addObj("arrival", arrival)
      .toString();
  }
}
