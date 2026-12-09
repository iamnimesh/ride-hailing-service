package com.example.ridehailing;

import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.util.List;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.TimeUnit;

import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.http.MediaType;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.MvcResult;

import com.jayway.jsonpath.JsonPath;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.Mockito.when;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

@SpringBootTest
@AutoConfigureMockMvc
class RideCancellationApiTest {

	private static final Instant BOOKED_AT = Instant.parse("2026-01-15T10:00:00Z");

	@Autowired
	private MockMvc mockMvc;

	@MockitoBean
	private Clock clock;

	@Test
	void freeCancellationWithinTwoMinutes() throws Exception {
		when(clock.instant()).thenReturn(BOOKED_AT, BOOKED_AT.plus(Duration.ofMinutes(1)));

		long userId = registerUser("CancelFree", "9300000001");
		long driverId = registerDriver("DriverFree", "9300000101", "HATCHBACK", 70.0, 10.0);
		long rideId = book(userId, 70.0, 10.0, "HATCHBACK");

		mockMvc.perform(post("/rides/{rideId}/cancel", rideId))
				.andExpect(status().isOk())
				.andExpect(jsonPath("$.rideId").value(rideId))
				.andExpect(jsonPath("$.status").value("CANCELLED"))
				.andExpect(jsonPath("$.cancellationFee").value(0.00));

		mockMvc.perform(get("/drivers/{id}", driverId))
				.andExpect(status().isOk())
				.andExpect(jsonPath("$.available").value(true));
	}

	@Test
	void thirtyRupeeFeeAfterTwoMinutes() throws Exception {
		when(clock.instant()).thenReturn(BOOKED_AT, BOOKED_AT.plus(Duration.ofMinutes(2).plusSeconds(1)));

		long userId = registerUser("CancelPaid", "9300000002");
		registerDriver("DriverPaid", "9300000102", "HATCHBACK", 71.0, 10.0);
		long rideId = book(userId, 71.0, 10.0, "HATCHBACK");

		mockMvc.perform(post("/rides/{rideId}/cancel", rideId))
				.andExpect(status().isOk())
				.andExpect(jsonPath("$.cancellationFee").value(30.00));
	}

	@Test
	void driverBecomesAvailableAfterCancellation() throws Exception {
		when(clock.instant()).thenReturn(BOOKED_AT, BOOKED_AT, BOOKED_AT);

		long userId = registerUser("Release", "9300000003");
		long driverId = registerDriver("ReleaseDriver", "9300000103", "HATCHBACK", 72.0, 10.0);
		long rideId = book(userId, 72.0, 10.0, "HATCHBACK");

		mockMvc.perform(get("/drivers/{id}", driverId))
				.andExpect(jsonPath("$.available").value(false));

		mockMvc.perform(post("/rides/{rideId}/cancel", rideId))
				.andExpect(status().isOk());

		mockMvc.perform(get("/drivers/{id}", driverId))
				.andExpect(jsonPath("$.available").value(true));

		long secondRideId = book(userId, 72.0, 10.0, "HATCHBACK");
		assertTrue(secondRideId > rideId);
	}

	@Test
	void cancellingAlreadyCancelledRideReturnsConflict() throws Exception {
		when(clock.instant()).thenReturn(BOOKED_AT, BOOKED_AT, BOOKED_AT);

		long userId = registerUser("Twice", "9300000004");
		registerDriver("TwiceDriver", "9300000104", "HATCHBACK", 73.0, 10.0);
		long rideId = book(userId, 73.0, 10.0, "HATCHBACK");

		mockMvc.perform(post("/rides/{rideId}/cancel", rideId))
				.andExpect(status().isOk());

		mockMvc.perform(post("/rides/{rideId}/cancel", rideId))
				.andExpect(status().isConflict())
				.andExpect(jsonPath("$.message").value("Ride already cancelled: " + rideId));
	}

	@Test
	void cancellingCompletedRideReturnsConflict() throws Exception {
		when(clock.instant()).thenReturn(BOOKED_AT, BOOKED_AT);

		long userId = registerUser("Done", "9300000005");
		registerDriver("DoneDriver", "9300000105", "HATCHBACK", 74.0, 10.0);
		long rideId = book(userId, 74.0, 10.0, "HATCHBACK");

		mockMvc.perform(post("/rides/{rideId}/end", rideId)
						.contentType(MediaType.APPLICATION_JSON)
						.content("""
								{"distanceKm":7.0}
								"""))
				.andExpect(status().isOk());

		mockMvc.perform(post("/rides/{rideId}/cancel", rideId))
				.andExpect(status().isConflict())
				.andExpect(jsonPath("$.message").value("Ride already completed: " + rideId));
	}

	@Test
	void completingCancelledRideReturnsConflict() throws Exception {
		when(clock.instant()).thenReturn(BOOKED_AT, BOOKED_AT, BOOKED_AT);

		long userId = registerUser("NoComplete", "9300000006");
		registerDriver("NoCompleteDriver", "9300000106", "HATCHBACK", 75.0, 10.0);
		long rideId = book(userId, 75.0, 10.0, "HATCHBACK");

		mockMvc.perform(post("/rides/{rideId}/cancel", rideId))
				.andExpect(status().isOk());

		mockMvc.perform(post("/rides/{rideId}/end", rideId)
						.contentType(MediaType.APPLICATION_JSON)
						.content("""
								{"distanceKm":7.0}
								"""))
				.andExpect(status().isConflict())
				.andExpect(jsonPath("$.message").value("Ride already cancelled: " + rideId));
	}

	@Test
	void cancelledRideAppearsInUserAndDriverHistory() throws Exception {
		when(clock.instant()).thenReturn(BOOKED_AT, BOOKED_AT);

		long userId = registerUser("History", "9300000007");
		long driverId = registerDriver("HistoryDriver", "9300000107", "HATCHBACK", 76.0, 10.0);
		long rideId = book(userId, 76.0, 10.0, "HATCHBACK");

		mockMvc.perform(post("/rides/{rideId}/cancel", rideId))
				.andExpect(status().isOk());

		mockMvc.perform(get("/users/{id}/rides", userId))
				.andExpect(status().isOk())
				.andExpect(jsonPath("$[0].rideId").value(rideId))
				.andExpect(jsonPath("$[0].status").value("CANCELLED"))
				.andExpect(jsonPath("$[0].cancellationFee").value(0.00))
				.andExpect(jsonPath("$[0].finalFare").doesNotExist());

		mockMvc.perform(get("/drivers/{id}/rides", driverId))
				.andExpect(status().isOk())
				.andExpect(jsonPath("$[0].status").value("CANCELLED"));
	}

	@Test
	void onlyOneConcurrentCancelOrCompleteSucceeds() throws Exception {
		when(clock.instant()).thenReturn(BOOKED_AT, BOOKED_AT, BOOKED_AT);

		long userId = registerUser("Race", "9300000008");
		registerDriver("RaceDriver", "9300000108", "HATCHBACK", 77.0, 10.0);
		long rideId = book(userId, 77.0, 10.0, "HATCHBACK");

		ExecutorService executor = Executors.newFixedThreadPool(2);
		try {
			CountDownLatch ready = new CountDownLatch(2);
			CountDownLatch start = new CountDownLatch(1);
			Future<Integer> cancel = executor.submit(() -> cancelWhenReleased(rideId, ready, start));
			Future<Integer> complete = executor.submit(() -> endWhenReleased(rideId, ready, start));
			assertTrue(ready.await(5, TimeUnit.SECONDS));
			start.countDown();

			List<Integer> statuses = List.of(cancel.get(10, TimeUnit.SECONDS), complete.get(10, TimeUnit.SECONDS));
			assertEquals(1, statuses.stream().filter(status -> status == 200).count(), "statuses=" + statuses);
			assertEquals(1, statuses.stream().filter(status -> status == 409).count(), "statuses=" + statuses);
		} finally {
			executor.shutdownNow();
		}

		MvcResult history = mockMvc.perform(get("/users/{id}/rides", userId))
				.andExpect(status().isOk())
				.andReturn();
		String rideStatus = JsonPath.read(history.getResponse().getContentAsString(), "$[0].status");
		assertTrue(rideStatus.equals("CANCELLED") || rideStatus.equals("COMPLETED"));
	}

	private int cancelWhenReleased(long rideId, CountDownLatch ready, CountDownLatch start) throws Exception {
		ready.countDown();
		assertTrue(start.await(5, TimeUnit.SECONDS));
		MvcResult result = mockMvc.perform(post("/rides/{rideId}/cancel", rideId))
				.andReturn();
		return result.getResponse().getStatus();
	}

	private int endWhenReleased(long rideId, CountDownLatch ready, CountDownLatch start) throws Exception {
		ready.countDown();
		assertTrue(start.await(5, TimeUnit.SECONDS));
		MvcResult result = mockMvc.perform(post("/rides/{rideId}/end", rideId)
						.contentType(MediaType.APPLICATION_JSON)
						.content("""
								{"distanceKm":7.0}
								"""))
				.andReturn();
		return result.getResponse().getStatus();
	}

	private long registerUser(String name, String phone) throws Exception {
		MvcResult created = mockMvc.perform(post("/users")
						.contentType(MediaType.APPLICATION_JSON)
						.content("""
								{"name":"%s","phone":"%s"}
								""".formatted(name, phone)))
				.andExpect(status().isCreated())
				.andReturn();
		return ((Number) JsonPath.read(created.getResponse().getContentAsString(), "$.id")).longValue();
	}

	private long registerDriver(String name, String phone, String carType, double latitude, double longitude)
			throws Exception {
		MvcResult created = mockMvc.perform(post("/drivers")
						.contentType(MediaType.APPLICATION_JSON)
						.content("""
								{"name":"%s","phone":"%s","carType":"%s","latitude":%s,"longitude":%s}
								""".formatted(name, phone, carType, latitude, longitude)))
				.andExpect(status().isCreated())
				.andReturn();
		return ((Number) JsonPath.read(created.getResponse().getContentAsString(), "$.id")).longValue();
	}

	private long book(long userId, double latitude, double longitude, String carType) throws Exception {
		MvcResult created = mockMvc.perform(post("/rides/book")
						.contentType(MediaType.APPLICATION_JSON)
						.content("""
								{"userId":%d,"pickupLatitude":%s,"pickupLongitude":%s,"carType":"%s"}
								""".formatted(userId, latitude, longitude, carType)))
				.andExpect(status().isCreated())
				.andReturn();
		return ((Number) JsonPath.read(created.getResponse().getContentAsString(), "$.rideId")).longValue();
	}

}
