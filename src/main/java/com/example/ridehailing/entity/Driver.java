package com.example.ridehailing.entity;

import jakarta.persistence.CascadeType;
import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.GeneratedValue;
import jakarta.persistence.GenerationType;
import jakarta.persistence.Id;
import jakarta.persistence.OneToOne;
import jakarta.persistence.Table;

@Entity
@Table(name = "drivers")
public class Driver {

	public static final double DEFAULT_RATING = 5.0;

	@Id
	@GeneratedValue(strategy = GenerationType.IDENTITY)
	private Long id;

	@Column(nullable = false)
	private String name;

	@Column(nullable = false)
	private String phone;

	@Column(nullable = false)
	private boolean available;

	@Column(nullable = false)
	private double rating = DEFAULT_RATING;

	@OneToOne(mappedBy = "driver", cascade = CascadeType.ALL, orphanRemoval = true)
	private Cab cab;

	protected Driver() {
	}

	public Driver(String name, String phone) {
		this(name, phone, DEFAULT_RATING);
	}

	public Driver(String name, String phone, double rating) {
		this.name = name;
		this.phone = phone;
		this.available = true;
		this.rating = rating;
	}

	public Long getId() {
		return id;
	}

	public String getName() {
		return name;
	}

	public String getPhone() {
		return phone;
	}

	public boolean isAvailable() {
		return available;
	}

	public double getRating() {
		return rating;
	}

	public void markUnavailable() {
		this.available = false;
	}

	public void markAvailable() {
		this.available = true;
	}

	public Cab getCab() {
		return cab;
	}

	public void setCab(Cab cab) {
		this.cab = cab;
	}

}
