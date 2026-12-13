package br.com.jorgemelo.nimbusfilemanager.geolocation.domain.repository.projection;

public interface MediaCoordinatesProjection {

	Long getId();

	Double getLatitude();

	Double getLongitude();

	/** Where the medium is now, to name it when its rebuild fails. */
	String getPath();
}