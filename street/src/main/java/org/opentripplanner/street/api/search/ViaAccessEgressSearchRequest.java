package org.opentripplanner.street.api.search;

import java.time.Duration;
import java.util.List;
import java.util.Objects;
import java.util.Set;
import org.jspecify.annotations.Nullable;
import org.opentripplanner.street.api.request.StreetSearchRequest;
import org.opentripplanner.street.model.vertex.Vertex;

/// The request of a [ViaAccessEgressSearch].
///
/// An access has an origin and no destination. An egress is an arriveBy search, which has a
/// destination and no origin. Each location must be linked to at least one vertex,
/// see [DirectStreetSearchRequest].
public final class ViaAccessEgressSearchRequest {

  private final StreetSearchRequest request;

  @Nullable
  private final Set<Vertex> from;

  private final List<StreetVia> vias;

  @Nullable
  private final Set<Vertex> to;

  private final Duration maxDuration;
  private final int maxStopCount;

  private ViaAccessEgressSearchRequest(Builder builder) {
    this.request = Objects.requireNonNull(builder.request);
    this.from =
      builder.from == null ? null : DirectStreetSearchRequest.requireLinked(builder.from, "origin");
    this.vias = List.copyOf(builder.vias);
    this.to =
      builder.to == null
        ? null
        : DirectStreetSearchRequest.requireLinked(builder.to, "destination");
    this.maxDuration = Objects.requireNonNull(builder.maxDuration);
    this.maxStopCount = builder.maxStopCount;

    if (vias.isEmpty()) {
      throw new IllegalArgumentException("At least one via location is required");
    }
    if (request.arriveBy() ? to == null || from != null : from == null || to != null) {
      throw new IllegalArgumentException(
        "An access needs an origin and an egress (arriveBy) a destination, but not both"
      );
    }
    if (maxStopCount < 0) {
      throw new IllegalArgumentException("Negative max stop count: " + maxStopCount);
    }
  }

  public static Builder of() {
    return new Builder();
  }

  /// The street request of the search. Its mode is used between the origin and the first via
  /// location of an access, or between the last via location and the destination of an egress. It
  /// starts at its start time, which is the latest arrival time for an egress.
  public StreetSearchRequest request() {
    return request;
  }

  /// The vertices of the origin of an access, or null for an egress.
  @Nullable
  public Set<Vertex> from() {
    return from;
  }

  /// The locations to visit in order, at least one. The first ones of the trip for an access, the
  /// last ones for an egress.
  public List<StreetVia> vias() {
    return vias;
  }

  /// The vertices of the destination of an egress, or null for an access.
  @Nullable
  public Set<Vertex> to() {
    return to;
  }

  /// The maximum time spent traveling between the origin or destination and a stop. Time spent
  /// waiting at via locations is not included.
  public Duration maxDuration() {
    return maxDuration;
  }

  /// The maximum number of stops found from each via location, or 0 for no limit.
  ///
  /// TODO Lower the limit for each via location, so that the total number of stops is limited.
  public int maxStopCount() {
    return maxStopCount;
  }

  public static final class Builder {

    private StreetSearchRequest request;
    private Set<Vertex> from;
    private List<StreetVia> vias = List.of();
    private Set<Vertex> to;
    private Duration maxDuration;
    private int maxStopCount = 0;

    private Builder() {}

    public Builder withRequest(StreetSearchRequest request) {
      this.request = request;
      return this;
    }

    public Builder withFrom(Set<Vertex> from) {
      this.from = from;
      return this;
    }

    public Builder withVias(List<StreetVia> vias) {
      this.vias = vias;
      return this;
    }

    public Builder withTo(Set<Vertex> to) {
      this.to = to;
      return this;
    }

    public Builder withMaxDuration(Duration maxDuration) {
      this.maxDuration = maxDuration;
      return this;
    }

    public Builder withMaxStopCount(int maxStopCount) {
      this.maxStopCount = maxStopCount;
      return this;
    }

    public ViaAccessEgressSearchRequest build() {
      return new ViaAccessEgressSearchRequest(this);
    }
  }
}
