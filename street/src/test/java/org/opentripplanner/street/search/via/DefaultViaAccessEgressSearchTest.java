package org.opentripplanner.street.search.via;

import static com.google.common.truth.Truth.assertThat;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.opentripplanner.street.model.StreetModelFactory.intersectionVertex;
import static org.opentripplanner.street.model.StreetModelFactory.streetEdge;
import static org.opentripplanner.street.model.StreetModelFactory.transitStopVertex;

import java.time.Duration;
import java.time.Instant;
import java.util.List;
import java.util.Set;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.EnumSource;
import org.locationtech.jts.geom.Coordinate;
import org.opentripplanner.service.vehiclerental.GeofencingZoneService;
import org.opentripplanner.street.api.path.StreetLeg;
import org.opentripplanner.street.api.request.StreetSearchRequest;
import org.opentripplanner.street.api.search.StreetVia;
import org.opentripplanner.street.api.search.ViaAccessEgressSearchRequest;
import org.opentripplanner.street.api.search.ViaStopArrival;
import org.opentripplanner.street.model.StreetMode;
import org.opentripplanner.street.model.StreetTraversalPermission;
import org.opentripplanner.street.model.edge.StreetTransitStopLink;
import org.opentripplanner.street.model.vertex.IntersectionVertex;
import org.opentripplanner.street.model.vertex.TransitStopVertex;
import org.opentripplanner.street.model.vertex.Vertex;
import org.opentripplanner.street.search.TraverseMode;
import org.opentripplanner.street.service.StreetLimitationParametersService;
import org.opentripplanner.street.service.streetdetails.NoopStreetDetailsService;

/// The street network is a line: ORIGIN -- VIA_1 -- VIA_2 -- FAR_VIA, with a short street to a stop
/// from each of the first two via locations. Each part takes a few minutes to walk, except the one
/// to FAR_VIA. The first part is long enough for driving to be clearly faster than walking.
class DefaultViaAccessEgressSearchTest {

  private static final Instant TIME = Instant.parse("2026-05-12T20:30:00Z");
  private static final Duration MAX_DURATION = Duration.ofMinutes(45);

  private static final IntersectionVertex ORIGIN = intersectionVertex("origin", 59.895, 10.7);
  private static final IntersectionVertex VIA_1 = intersectionVertex("via1", 59.902, 10.7);
  private static final IntersectionVertex VIA_2 = intersectionVertex("via2", 59.904, 10.7);
  private static final IntersectionVertex FAR_VIA = intersectionVertex("farVia", 59.905, 10.7);
  private static final IntersectionVertex STOP_1_STREET = intersectionVertex(
    "stop1Street",
    59.902,
    10.7005
  );
  private static final IntersectionVertex STOP_2_STREET = intersectionVertex(
    "stop2Street",
    59.904,
    10.7005
  );
  private static final TransitStopVertex STOP_1 = transitStopVertex(
    1,
    new Coordinate(10.7005, 59.902)
  );
  private static final TransitStopVertex STOP_2 = transitStopVertex(
    2,
    new Coordinate(10.7005, 59.904)
  );

  static {
    connect(ORIGIN, VIA_1);
    connect(VIA_1, VIA_2);
    streetEdge(VIA_2, FAR_VIA, 10_000, StreetTraversalPermission.ALL);
    streetEdge(FAR_VIA, VIA_2, 10_000, StreetTraversalPermission.ALL);
    connect(VIA_1, STOP_1_STREET);
    connect(VIA_2, STOP_2_STREET);
    link(STOP_1_STREET, STOP_1);
    link(STOP_2_STREET, STOP_2);
  }

  private final DefaultViaAccessEgressSearch subject = new DefaultViaAccessEgressSearch(
    StreetLimitationParametersService.DEFAULT,
    GeofencingZoneService.EMPTY,
    () -> {}
  );

  @Test
  void accessVisitsTheViaBeforeTheStop() {
    var result = find(stops(access(StreetMode.WALK, via(VIA_1))), STOP_1, 1);

    var legs = legs(result);
    assertThat(legs.stream().map(l -> l.from().vertex()))
      .containsExactly(ORIGIN, VIA_1)
      .inOrder();
    assertThat(legs.stream().map(l -> l.to().vertex()))
      .containsExactly(VIA_1, STOP_1)
      .inOrder();
    assertEquals(TIME, result.arrival().startTime());
  }

  @Test
  void egressVisitsTheViaAfterTheStop() {
    var result = find(stops(egress(StreetMode.WALK, via(VIA_1))), STOP_1, 1);

    var legs = legs(result);
    assertThat(legs.stream().map(l -> l.from().vertex()))
      .containsExactly(STOP_1, VIA_1)
      .inOrder();
    assertThat(legs.stream().map(l -> l.to().vertex()))
      .containsExactly(VIA_1, ORIGIN)
      .inOrder();
    assertEquals(TIME, result.arrival().endTime());
  }

  @Test
  void stopsAreFoundFromEachViaReached() {
    var results = stops(access(StreetMode.WALK, via(VIA_1), via(VIA_2)));

    assertThat(results.stream().map(r -> r.numberOfViaLocationsVisited())).containsAtLeast(1, 2);
    assertEquals(
      VIA_2,
      legs(find(results, STOP_2, 2))
        .get(1)
        .to()
        .vertex()
    );
  }

  /// Walking to the second via location takes longer than the maximum duration, so only the stops
  /// found from the first one are returned.
  @Test
  void stopsAreFoundFromTheViasReachedBeforeTheChainFails() {
    var results = stops(access(StreetMode.WALK, via(VIA_1), via(FAR_VIA)));

    assertThat(results).isNotEmpty();
    assertThat(results.stream().map(r -> r.numberOfViaLocationsVisited())).containsExactly(1, 1);
  }

  /// The via location is far away, but connected by a short street, so only the straight-line check
  /// can reject it.
  @Test
  void viaTooFarAwayInAStraightLineIsNotSearched() {
    var origin = intersectionVertex("lineOrigin", 59.8, 10.7);
    var via = intersectionVertex("lineVia", 59.9, 10.7);
    var stopStreet = intersectionVertex("lineStopStreet", 59.9, 10.7005);
    streetEdge(origin, via, 10, StreetTraversalPermission.ALL);
    connect(via, stopStreet);
    link(stopStreet, transitStopVertex(3, new Coordinate(10.7005, 59.9)));
    var request = ViaAccessEgressSearchRequest.of()
      .withRequest(streetRequest(StreetMode.WALK, false))
      .withFrom(Set.of(origin))
      .withVias(List.of(via(via)))
      .withMaxDuration(MAX_DURATION)
      .build();

    assertThat(subject.findStops(request)).isEmpty();
  }

  /// The traveler waits longer than the maximum duration, but the duration only limits traveling.
  @Test
  void waitingDoesNotCountTowardsTheMaxDurationButIsPartOfTheArrival() {
    var wait = Duration.ofHours(1);
    var withoutWait = find(stops(access(StreetMode.WALK, via(VIA_1))), STOP_1, 1).arrival();

    var withWait = find(
      stops(access(StreetMode.WALK, new StreetVia(Set.of(VIA_1), wait))),
      STOP_1,
      1
    ).arrival();

    assertEquals(withoutWait.duration().plus(wait), withWait.duration());
    assertEquals(wait, withWait.waitingDuration());
    assertEquals(withoutWait.generalizedCost(), withWait.generalizedCost());
  }

  /// A vehicle driven by someone else takes the traveler to the via location, the stop is walked to
  /// from there.
  @ParameterizedTest
  @EnumSource(names = { "CAR_PICKUP", "CAR_HAILING", "TAXI" })
  void accessUsesThePickupOnlyToTheVia(StreetMode mode) {
    var legs = legs(find(stops(access(mode, via(VIA_1))), STOP_1, 1));

    assertThat(modes(legsTo(legs, VIA_1))).contains(TraverseMode.CAR);
    assertThat(modes(legsFrom(legs, VIA_1))).containsExactly(TraverseMode.WALK);
  }

  /// The pickup is used at the end of the trip, between the last via location and the destination.
  /// The traveler walks from the stop through the other via locations.
  @ParameterizedTest
  @EnumSource(names = { "CAR_PICKUP", "CAR_HAILING", "TAXI" })
  void egressUsesThePickupOnlyFromTheLastVia(StreetMode mode) {
    var legs = legs(find(stops(egress(mode, via(VIA_2), via(VIA_1))), STOP_2, 2));

    assertThat(modes(legsTo(legs, VIA_1))).containsExactly(TraverseMode.WALK, TraverseMode.WALK);
    assertThat(modes(legsFrom(legs, VIA_1))).contains(TraverseMode.CAR);
  }

  @Test
  void maxStopCountLimitsTheStopsFoundFromEachVia() {
    var request = ViaAccessEgressSearchRequest.of()
      .withRequest(streetRequest(StreetMode.WALK, false))
      .withFrom(Set.of(ORIGIN))
      .withVias(List.of(via(VIA_1), via(VIA_2)))
      .withMaxDuration(MAX_DURATION)
      .withMaxStopCount(1)
      .build();

    var results = subject.findStops(request);

    assertThat(results.stream().map(r -> r.stopId())).containsExactly(
      STOP_1.getId(),
      STOP_2.getId()
    );
  }

  @Test
  void accessNeedsAnOriginAndEgressADestination() {
    var builder = ViaAccessEgressSearchRequest.of()
      .withVias(List.of(via(VIA_1)))
      .withMaxDuration(MAX_DURATION);

    assertThrows(IllegalArgumentException.class, () ->
      builder.withRequest(streetRequest(StreetMode.WALK, false)).withTo(Set.of(ORIGIN)).build()
    );
    assertThrows(IllegalArgumentException.class, () ->
      builder.withRequest(streetRequest(StreetMode.WALK, true)).withFrom(Set.of(ORIGIN)).build()
    );
  }

  private List<ViaStopArrival> stops(ViaAccessEgressSearchRequest request) {
    return subject.findStops(request);
  }

  private static ViaStopArrival find(List<ViaStopArrival> results, TransitStopVertex stop, int n) {
    return results
      .stream()
      .filter(r -> r.stopId().equals(stop.getId()) && r.numberOfViaLocationsVisited() == n)
      .findFirst()
      .orElseThrow();
  }

  private static ViaAccessEgressSearchRequest access(StreetMode mode, StreetVia... vias) {
    return ViaAccessEgressSearchRequest.of()
      .withRequest(streetRequest(mode, false))
      .withFrom(Set.of(ORIGIN))
      .withVias(List.of(vias))
      .withMaxDuration(MAX_DURATION)
      .build();
  }

  /// An egress to the origin of the network, so that the parts are the same as for an access.
  private static ViaAccessEgressSearchRequest egress(StreetMode mode, StreetVia... vias) {
    return ViaAccessEgressSearchRequest.of()
      .withRequest(streetRequest(mode, true))
      .withVias(List.of(vias))
      .withTo(Set.of(ORIGIN))
      .withMaxDuration(MAX_DURATION)
      .build();
  }

  private static StreetSearchRequest streetRequest(StreetMode mode, boolean arriveBy) {
    return StreetSearchRequest.of()
      .withStartTime(TIME)
      .withArriveBy(arriveBy)
      .withMode(mode)
      .build();
  }

  private static StreetVia via(Vertex vertex) {
    return new StreetVia(Set.of(vertex), Duration.ZERO);
  }

  private static List<StreetLeg> legs(ViaStopArrival result) {
    return result.arrival().toPath().computeLegs(0, new NoopStreetDetailsService());
  }

  private static List<TraverseMode> modes(List<StreetLeg> legs) {
    return legs.stream().map(StreetLeg::computeMode).toList();
  }

  private static List<StreetLeg> legsTo(List<StreetLeg> legs, Vertex vertex) {
    var end = legs
      .stream()
      .map(l -> l.to().vertex())
      .toList()
      .indexOf(vertex);
    return legs.subList(0, end + 1);
  }

  private static List<StreetLeg> legsFrom(List<StreetLeg> legs, Vertex vertex) {
    var start = legs
      .stream()
      .map(l -> l.from().vertex())
      .toList()
      .indexOf(vertex);
    return legs.subList(start, legs.size());
  }

  private static void connect(IntersectionVertex a, IntersectionVertex b) {
    streetEdge(a, b);
    streetEdge(b, a);
  }

  private static void link(IntersectionVertex street, TransitStopVertex stop) {
    StreetTransitStopLink.createStreetTransitStopLink(street, stop);
    StreetTransitStopLink.createStreetTransitStopLink(stop, street);
  }
}
