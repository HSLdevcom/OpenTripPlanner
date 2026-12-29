package org.opentripplanner.street.search.via;

import java.time.Duration;
import java.time.Instant;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import java.util.Objects;
import java.util.Optional;
import java.util.Set;
import org.jspecify.annotations.Nullable;
import org.opentripplanner.street.api.path.StreetPath;
import org.opentripplanner.street.api.request.RentalPeriod;
import org.opentripplanner.street.api.request.StreetSearchRequest;
import org.opentripplanner.street.api.search.StreetVia;
import org.opentripplanner.street.geometry.SphericalDistanceLibrary;
import org.opentripplanner.street.model.StreetMode;
import org.opentripplanner.street.model.vertex.Vertex;

/// The parts of a way through via locations, one for each two consecutive locations, searched one
/// at a time. A departure search runs forward in time from the first location, and each part starts
/// the minimum wait time of its via location after the previous part ends. An arriveBy search runs
/// backward in time from the last location, and each part ends the minimum wait time of its via
/// location before the next part starts.
///
/// The way may lack an origin or a destination and start or end at a via location instead, like the
/// access or egress of a transit search, which continues from the via location to a stop.
///
/// The mode of the request is used for the part from the origin, or for a way without an origin, the
/// part to the destination. The other parts use [ViaPartSearch#modeAfterFirstVia(StreetMode)].
///
/// The time spent traveling, without the waiting, is limited by the maximum duration. Each part may
/// only use what is left of it after the parts searched before it. The same goes for the timeout of
/// the request, which limits the time spent searching all the parts.
///
/// A chain holds the state of a single search.
public final class ViaChain {

  private final ViaPartSearch partSearch;
  private final StreetSearchRequest request;
  private final boolean startsAtOrigin;
  private final boolean endsAtDestination;

  /// The locations in the order they are visited.
  private final List<Set<Vertex>> locations;

  /// The minimum wait time at each location, zero at the origin and the destination.
  private final List<Duration> waits;

  /// The parts found, by their index in time.
  private final StreetPath[] parts;

  private final long deadline;
  private Instant time;
  private Duration durationLeft;
  private int numberOfPartsSearched = 0;

  ViaChain(
    ViaPartSearch partSearch,
    StreetSearchRequest request,
    @Nullable Set<Vertex> from,
    List<StreetVia> vias,
    @Nullable Set<Vertex> to,
    Duration maxDuration
  ) {
    if (from == null && to == null) {
      throw new IllegalArgumentException("A chain needs an origin or a destination");
    }
    this.partSearch = Objects.requireNonNull(partSearch);
    this.request = Objects.requireNonNull(request);
    this.startsAtOrigin = from != null;
    this.endsAtDestination = to != null;
    this.locations = new ArrayList<>();
    this.waits = new ArrayList<>();
    if (from != null) {
      locations.add(from);
      waits.add(Duration.ZERO);
    }
    for (var via : vias) {
      locations.add(via.vertices());
      waits.add(via.minimumWaitTime());
    }
    if (to != null) {
      locations.add(to);
      waits.add(Duration.ZERO);
    }
    if (locations.size() < 2) {
      throw new IllegalArgumentException("A chain needs at least two locations");
    }
    this.parts = new StreetPath[locations.size() - 1];
    this.time = request.startTime();
    this.durationLeft = Objects.requireNonNull(maxDuration);
    this.deadline = System.nanoTime() + request.timeout().toNanos();
  }

  /// True if there are parts left to search.
  public boolean hasNext() {
    return numberOfPartsSearched < parts.length;
  }

  /// Search the next part. If it can't be found, the parts after it can't be searched either. A part
  /// which is too long for the duration left, even in a straight line at the maximum speed of its
  /// mode, is not searched at all.
  ///
  /// @return the part, or empty if it can't be found within the duration or the timeout left
  public Optional<StreetPath> searchNext() {
    if (!hasNext()) {
      throw new IllegalStateException("All the parts are searched");
    }
    int i = request.arriveBy() ? parts.length - 1 - numberOfPartsSearched : numberOfPartsSearched;
    var timeoutLeft = timeoutLeft();
    if (
      !durationLeft.isPositive() ||
      !timeoutLeft.isPositive() ||
      minimumTravelSeconds(i) >= durationLeft.toSeconds()
    ) {
      numberOfPartsSearched = parts.length;
      return Optional.empty();
    }
    var path = partSearch.search(
      partRequest(i, timeoutLeft),
      locations.get(i),
      locations.get(i + 1),
      durationLeft
    );
    if (path.isEmpty()) {
      numberOfPartsSearched = parts.length;
      return Optional.empty();
    }
    var part = path.get();
    parts[i] = part;
    numberOfPartsSearched++;
    // Waiting doesn't slow down the search or inconvenience the traveler like traveling does
    durationLeft = durationLeft.minus(part.duration());
    time = request.arriveBy()
      ? part.startTime().minus(waits.get(i))
      : part.endTime().plus(waits.get(i + 1));
    return path;
  }

  /// The parts found so far, in the order of time.
  public List<StreetPath> parts() {
    return Arrays.stream(parts).filter(Objects::nonNull).toList();
  }

  /// The time the next part starts, or ends for arriveBy searches, which is after waiting at the
  /// location reached last.
  public Instant time() {
    return time;
  }

  /// The maximum duration left for traveling after the parts found so far.
  public Duration durationLeft() {
    return durationLeft;
  }

  /// The time left for searching.
  public Duration timeoutLeft() {
    return Duration.ofNanos(deadline - System.nanoTime());
  }

  /// The shortest time it could take to travel through all the locations, going in a straight line
  /// at the maximum speed of the mode of each part. Each part may start at any vertex of its first
  /// location and end at any vertex of its last location, so the closest ones are used.
  public double minimumTravelSeconds() {
    double seconds = 0;
    for (int i = 0; i < parts.length; i++) {
      seconds += minimumTravelSeconds(i);
    }
    return seconds;
  }

  /// The shortest time it could take to travel from location `i` to location `i + 1`, see
  /// [#minimumTravelSeconds()].
  private double minimumTravelSeconds(int i) {
    double distance = shortestDistance(locations.get(i), locations.get(i + 1));
    return distance / partSearch.maxSpeed(request, partMode(i));
  }

  /// The mode of the part from location `i` to location `i + 1`.
  private StreetMode partMode(int i) {
    return i == modePart() ? request.mode() : ViaPartSearch.modeAfterFirstVia(request.mode());
  }

  /// The part using the mode of the request.
  private int modePart() {
    return startsAtOrigin ? 0 : parts.length - 1;
  }

  /// The street request for the part from location `i` to location `i + 1`.
  ///
  /// @param timeout the time left for searching
  private StreetSearchRequest partRequest(int i, Duration timeout) {
    boolean isFromOrigin = startsAtOrigin && i == 0;
    boolean isToDestination = endsAtDestination && i == parts.length - 1;
    var builder = StreetSearchRequest.copyOf(request)
      .withStartTime(time)
      .withTimeout(timeout)
      .withMode(partMode(i))
      .withFromEnvelope(
        isFromOrigin ? request.fromEnvelope() : ViaPartSearch.closenessEnvelope(locations.get(i))
      )
      .withToEnvelope(
        isToDestination
          ? request.toEnvelope()
          : ViaPartSearch.closenessEnvelope(locations.get(i + 1))
      );

    var rentalPeriod = request.rentalPeriod();
    if (i == modePart() && rentalPeriod != null) {
      // Only this part can rent a vehicle. It might not be searched first, so the rental period
      // is moved to the time of the part.
      builder.withRentalPeriod(shift(rentalPeriod, request.startTime(), time));
    }
    if (!isToDestination) {
      // A rented vehicle must be dropped off before visiting a via location
      builder
        .withBike(b -> b.withRental(r -> r.withAllowArrivingInRentedVehicleAtDestination(false)))
        .withCar(c -> c.withRental(r -> r.withAllowArrivingInRentedVehicleAtDestination(false)))
        .withScooter(s ->
          s.withRental(r -> r.withAllowArrivingInRentedVehicleAtDestination(false))
        );
    }
    return builder.build();
  }

  /// The shortest straight-line distance between any of the vertices in `from` and any of the
  /// vertices in `to`.
  private static double shortestDistance(Set<Vertex> from, Set<Vertex> to) {
    double shortest = Double.POSITIVE_INFINITY;
    for (var a : from) {
      for (var b : to) {
        shortest = Math.min(
          shortest,
          SphericalDistanceLibrary.distance(a.getCoordinate(), b.getCoordinate())
        );
      }
    }
    return shortest;
  }

  /// Move the rental period by the time between the start of the original search and the part.
  private static RentalPeriod shift(RentalPeriod period, Instant originalTime, Instant newTime) {
    var shift = Duration.between(originalTime, newTime);
    return new RentalPeriod(period.start().plus(shift), period.end().plus(shift));
  }
}
