package com.example.ridehailing;

import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.http.MediaType;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.MvcResult;

import com.example.ridehailing.service.DistanceCalculator;
import com.jayway.jsonpath.JsonPath;

import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

@SpringBootTest(properties = {
		"ride.matching.strategy=highest-rated",
		"spring.datasource.url=jdbc:h2:mem:ridehailing-highest-rated;DB_CLOSE_DELAY=-1;"
})
@AutoConfigureMockMvc
class HighestRatedDriverMatchingBookingTest {

	@Autowired
	private MockMvc mockMvc;

	@Test
	void selectsHighestRatedDriverInsideTheRadius() throws Exception {
		long userId = registerUser("RatedUser", "9800000001");
		long nearerLowerRated = registerDriver("NearLow", "9800000101", "SEDAN", 0.01, 0.0, 3.0);
		long fartherHigherRated = registerDriver("FarHigh", "9800000102", "SEDAN", 0.03, 0.0, 4.5);

		mockMvc.perform(post("/rides/book")
						.contentType(MediaType.APPLICATION_JSON)
						.content(bookJson(userId, 0.0, 0.0, "SEDAN")))
				.andExpect(status().isCreated())
				.andExpect(jsonPath("$.driverId").value(fartherHigherRated));

		mockMvc.perform(get("/drivers/{id}", nearerLowerRated))
				.andExpect(jsonPath("$.available").value(true));
	}

	@Test
	void prefersNearestDriverWhenRatingsAreEqual() throws Exception {
		long userId = registerUser("TieUser", "9800000002");
		long nearer = registerDriver("NearTie", "9800000103", "HATCHBACK", 10.01, 0.0, 4.0);
		long farther = registerDriver("FarTie", "9800000104", "HATCHBACK", 10.03, 0.0, 4.0);

		mockMvc.perform(post("/rides/book")
						.contentType(MediaType.APPLICATION_JSON)
						.content(bookJson(userId, 10.0, 0.0, "HATCHBACK")))
				.andExpect(status().isCreated())
				.andExpect(jsonPath("$.driverId").value(nearer));

		mockMvc.perform(get("/drivers/{id}", farther))
				.andExpect(jsonPath("$.available").value(true));
	}

	@Test
	void prefersLowerDriverIdWhenRatingAndDistanceAreEqual() throws Exception {
		long userId = registerUser("IdUser", "9800000003");
		long lowerId = registerDriver("First", "9800000105", "SEDAN", 20.0, 0.0, 4.5);
		long higherId = registerDriver("Second", "9800000106", "SEDAN", 20.0, 0.0, 4.5);

		mockMvc.perform(post("/rides/book")
						.contentType(MediaType.APPLICATION_JSON)
						.content(bookJson(userId, 20.0, 0.0, "SEDAN")))
				.andExpect(status().isCreated())
				.andExpect(jsonPath("$.driverId").value(lowerId));

		mockMvc.perform(get("/drivers/{id}", higherId))
				.andExpect(jsonPath("$.available").value(true));
	}

	@Test
	void ignoresHigherRatedDriverOutsideTheRadius() throws Exception {
		double pickupLatitude = 30.0;
		assertTrue(DistanceCalculator.haversineKm(pickupLatitude, 0.0, 30.04, 0.0) <= 5);
		assertTrue(DistanceCalculator.haversineKm(pickupLatitude, 0.0, 30.05, 0.0) > 5);

		long userId = registerUser("RadiusUser", "9800000004");
		long inside = registerDriver("Inside", "9800000107", "HATCHBACK", 30.04, 0.0, 3.0);
		long outside = registerDriver("Outside", "9800000108", "HATCHBACK", 30.05, 0.0, 5.0);

		mockMvc.perform(post("/rides/book")
						.contentType(MediaType.APPLICATION_JSON)
						.content(bookJson(userId, pickupLatitude, 0.0, "HATCHBACK")))
				.andExpect(status().isCreated())
				.andExpect(jsonPath("$.driverId").value(inside));

		mockMvc.perform(get("/drivers/{id}", outside))
				.andExpect(jsonPath("$.available").value(true));
	}

	@Test
	void returnsConflictWhenNoDriverIsAvailable() throws Exception {
		long userId = registerUser("NoneUser", "9800000005");

		mockMvc.perform(post("/rides/book")
						.contentType(MediaType.APPLICATION_JSON)
						.content(bookJson(userId, 40.0, 0.0, "SEDAN")))
				.andExpect(status().isConflict())
				.andExpect(jsonPath("$.message").value("No eligible driver found"));
	}

	@Test
	void booksTheNextHighestRatedDriverWhenThePreferredDriverIsAlreadyClaimed() throws Exception {
		long firstUserId = registerUser("BestUser", "9800000006");
		long secondUserId = registerUser("NextUser", "9800000007");
		long highestRated = registerDriver("Best", "9800000109", "SEDAN", 50.02, 0.0, 4.5);
		long lowerRated = registerDriver("Next", "9800000110", "SEDAN", 50.0, 0.0, 3.5);

		mockMvc.perform(post("/rides/book")
						.contentType(MediaType.APPLICATION_JSON)
						.content(bookJson(firstUserId, 50.0, 0.0, "SEDAN")))
				.andExpect(status().isCreated())
				.andExpect(jsonPath("$.driverId").value(highestRated));

		mockMvc.perform(post("/rides/book")
						.contentType(MediaType.APPLICATION_JSON)
						.content(bookJson(secondUserId, 50.0, 0.0, "SEDAN")))
				.andExpect(status().isCreated())
				.andExpect(jsonPath("$.driverId").value(lowerRated));
	}

	@Test
	void keepsRequestedCarTypeAheadOfAHigherRatedUpgrade() throws Exception {
		long userId = registerUser("TypeUser", "9800000008");
		long hatchback = registerDriver("Hatch", "9800000111", "HATCHBACK", 60.02, 0.0, 3.0);
		long sedan = registerDriver("Sedan", "9800000112", "SEDAN", 60.0, 0.0, 5.0);

		mockMvc.perform(post("/rides/book")
						.contentType(MediaType.APPLICATION_JSON)
						.content(bookJson(userId, 60.0, 0.0, "HATCHBACK")))
				.andExpect(status().isCreated())
				.andExpect(jsonPath("$.driverId").value(hatchback))
				.andExpect(jsonPath("$.assignedCarType").value("HATCHBACK"));

		mockMvc.perform(get("/drivers/{id}", sedan))
				.andExpect(jsonPath("$.available").value(true));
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
			double rating) throws Exception {
		MvcResult created = mockMvc.perform(post("/drivers")
						.contentType(MediaType.APPLICATION_JSON)
						.content("""
								{"name":"%s","phone":"%s","carType":"%s","latitude":%s,"longitude":%s,"rating":%s}
								""".formatted(name, phone, carType, latitude, longitude, rating)))
				.andExpect(status().isCreated())
				.andReturn();
		return ((Number) JsonPath.read(created.getResponse().getContentAsString(), "$.id")).longValue();
	}

}
