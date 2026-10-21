package com.example.ridehailing;

import java.util.Set;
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
import org.springframework.test.context.TestPropertySource;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.MvcResult;

import com.example.ridehailing.service.DistanceCalculator;
import com.jayway.jsonpath.JsonPath;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

@SpringBootTest
@AutoConfigureMockMvc
@TestPropertySource(properties = "ride.matching.strategy=nearest")
class NearestDriverMatchingBookingTest {

	@Autowired
	private MockMvc mockMvc;

	@Test
	void selectsNearestDriverInsideRadiusAndIgnoresRating() throws Exception {
		double pickupLatitude = -70.0;
		double pickupLongitude = 70.0;
		assertTrue(DistanceCalculator.haversineKm(pickupLatitude, pickupLongitude, -70.03, pickupLongitude) <= 5);
		assertTrue(DistanceCalculator.haversineKm(pickupLatitude, pickupLongitude, -70.05, pickupLongitude) > 5);

		long userId = registerUser("NearUser", "9700000001");
		long nearerLowerRated = registerDriver("NearLow", "9700000101", "HATCHBACK", -70.01, pickupLongitude, 3.0);
		long fartherHigherRated = registerDriver("FarHigh", "9700000102", "HATCHBACK", -70.03, pickupLongitude, 5.0);
		long outsideRadius = registerDriver("Outside", "9700000103", "HATCHBACK", -70.05, pickupLongitude, 5.0);

		mockMvc.perform(post("/rides/book")
						.contentType(MediaType.APPLICATION_JSON)
						.content(bookJson(userId, pickupLatitude, pickupLongitude, "HATCHBACK")))
				.andExpect(status().isCreated())
				.andExpect(jsonPath("$.driverId").value(nearerLowerRated));

		mockMvc.perform(get("/drivers/{id}", nearerLowerRated))
				.andExpect(status().isOk())
				.andExpect(jsonPath("$.available").value(false))
				.andExpect(jsonPath("$.rating").value(3.0));
		mockMvc.perform(get("/drivers/{id}", fartherHigherRated))
				.andExpect(jsonPath("$.available").value(true));
		mockMvc.perform(get("/drivers/{id}", outsideRadius))
				.andExpect(jsonPath("$.available").value(true));
	}

	@Test
	void returnsConflictWhenNoDriverIsWithinRadius() throws Exception {
		long userId = registerUser("EmptyUser", "9700000002");

		mockMvc.perform(post("/rides/book")
						.contentType(MediaType.APPLICATION_JSON)
						.content(bookJson(userId, -72.0, 70.0, "HATCHBACK")))
				.andExpect(status().isConflict())
				.andExpect(jsonPath("$.message").value("No eligible driver found"));
	}

	@Test
	void returnsConflictWhenTheOnlyNearbyDriverIsAlreadyBooked() throws Exception {
		long firstUserId = registerUser("TakenUser", "9700000003");
		long secondUserId = registerUser("LateUser", "9700000004");
		long driverId = registerDriver("Only", "9700000104", "SEDAN", -74.0, 70.0, null);

		mockMvc.perform(post("/rides/book")
						.contentType(MediaType.APPLICATION_JSON)
						.content(bookJson(firstUserId, -74.0, 70.0, "SEDAN")))
				.andExpect(status().isCreated())
				.andExpect(jsonPath("$.driverId").value(driverId));

		mockMvc.perform(post("/rides/book")
						.contentType(MediaType.APPLICATION_JSON)
						.content(bookJson(secondUserId, -74.0, 70.0, "SEDAN")))
				.andExpect(status().isConflict())
				.andExpect(jsonPath("$.message").value("No eligible driver found"));
	}

	@Test
	void booksTheNextNearestDriverWhenThePreferredDriverIsAlreadyClaimed() throws Exception {
		long firstUserId = registerUser("FirstUser", "9700000005");
		long secondUserId = registerUser("SecondUser", "9700000006");
		long nearerDriver = registerDriver("Preferred", "9700000105", "HATCHBACK", -76.0, 70.0, 4.0);
		long fartherDriver = registerDriver("Fallback", "9700000106", "HATCHBACK", -76.02, 70.0, 5.0);

		mockMvc.perform(post("/rides/book")
						.contentType(MediaType.APPLICATION_JSON)
						.content(bookJson(firstUserId, -76.0, 70.0, "HATCHBACK")))
				.andExpect(status().isCreated())
				.andExpect(jsonPath("$.driverId").value(nearerDriver));

		mockMvc.perform(post("/rides/book")
						.contentType(MediaType.APPLICATION_JSON)
						.content(bookJson(secondUserId, -76.0, 70.0, "HATCHBACK")))
				.andExpect(status().isCreated())
				.andExpect(jsonPath("$.driverId").value(fartherDriver));
	}

	@Test
	void concurrentBookingsClaimDifferentDrivers() throws Exception {
		long firstUserId = registerUser("RaceA", "9700000007");
		long secondUserId = registerUser("RaceB", "9700000008");
		long firstDriverId = registerDriver("RaceOne", "9700000107", "HATCHBACK", -78.0, 70.0, null);
		long secondDriverId = registerDriver("RaceTwo", "9700000108", "HATCHBACK", -78.0, 70.0, null);

		ExecutorService executor = Executors.newFixedThreadPool(2);
		try {
			CountDownLatch ready = new CountDownLatch(2);
			CountDownLatch start = new CountDownLatch(1);
			Future<MvcResult> first = executor.submit(() -> bookWhenReleased(firstUserId, -78.0, 70.0, ready, start));
			Future<MvcResult> second = executor.submit(() -> bookWhenReleased(secondUserId, -78.0, 70.0, ready, start));
			assertTrue(ready.await(5, TimeUnit.SECONDS));
			start.countDown();

			MvcResult firstResult = first.get(10, TimeUnit.SECONDS);
			MvcResult secondResult = second.get(10, TimeUnit.SECONDS);
			assertEquals(201, firstResult.getResponse().getStatus());
			assertEquals(201, secondResult.getResponse().getStatus());
			long firstAssigned = driverIdOf(firstResult);
			long secondAssigned = driverIdOf(secondResult);
			assertNotEquals(firstAssigned, secondAssigned);
			assertEquals(Set.of(firstDriverId, secondDriverId), Set.of(firstAssigned, secondAssigned));
		} finally {
			executor.shutdownNow();
		}

		mockMvc.perform(get("/drivers/{id}", firstDriverId))
				.andExpect(status().isOk())
				.andExpect(jsonPath("$.available").value(false));
		mockMvc.perform(get("/drivers/{id}", secondDriverId))
				.andExpect(status().isOk())
				.andExpect(jsonPath("$.available").value(false));
	}

	@Test
	void omittedRatingDefaultsToFive() throws Exception {
		long driverId = registerDriver("Unrated", "9700000109", "SEDAN", -80.0, 70.0, null);

		mockMvc.perform(get("/drivers/{id}", driverId))
				.andExpect(status().isOk())
				.andExpect(jsonPath("$.rating").value(5.0))
				.andExpect(jsonPath("$.available").value(true));
	}

	private MvcResult bookWhenReleased(long userId, double latitude, double longitude, CountDownLatch ready,
			CountDownLatch start) throws Exception {
		ready.countDown();
		assertTrue(start.await(5, TimeUnit.SECONDS));
		return mockMvc.perform(post("/rides/book")
						.contentType(MediaType.APPLICATION_JSON)
						.content(bookJson(userId, latitude, longitude, "HATCHBACK")))
				.andReturn();
	}

	private static long driverIdOf(MvcResult result) throws Exception {
		return ((Number) JsonPath.read(result.getResponse().getContentAsString(), "$.driverId")).longValue();
	}

	private static String bookJson(long userId, double latitude, double longitude, String carType) {
		return """
				{"userId":%d,"pickupLatitude":%s,"pickupLongitude":%s,"carType":"%s"}
				""".formatted(userId, latitude, longitude, carType);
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

	private long registerDriver(String name, String phone, String carType, double latitude, double longitude,
			Double rating) throws Exception {
		String ratingField = rating == null ? "" : ",\"rating\":" + rating;
		MvcResult created = mockMvc.perform(post("/drivers")
						.contentType(MediaType.APPLICATION_JSON)
						.content("""
								{"name":"%s","phone":"%s","carType":"%s","latitude":%s,"longitude":%s%s}
								""".formatted(name, phone, carType, latitude, longitude, ratingField)))
				.andExpect(status().isCreated())
				.andReturn();
		return ((Number) JsonPath.read(created.getResponse().getContentAsString(), "$.id")).longValue();
	}

}
