package com.toadzip.backend.location.service;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyInt;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

import com.toadzip.backend.location.domain.AddressPlace;
import com.toadzip.backend.location.domain.GeocodedAddress;
import com.toadzip.backend.location.domain.JusoAddress;
import com.toadzip.backend.location.domain.UtmKCoordinate;
import com.toadzip.backend.location.domain.Wgs84Coordinate;
import com.toadzip.backend.location.dto.AddressPlaceResult;
import com.toadzip.backend.location.dto.AddressPlaceResult.Outcome;
import com.toadzip.backend.location.exception.AddressLookupException;
import com.toadzip.backend.location.repository.external.JusoAddressClient;
import com.toadzip.backend.location.repository.external.NaverGeocodingClient;
import java.math.BigDecimal;
import java.util.List;
import java.util.Optional;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Nested;
import org.junit.jupiter.api.Test;

class AddressPlaceLookupTest {
    private static final Wgs84Coordinate SPOT =
            new Wgs84Coordinate(new BigDecimal("37.4100000"), new BigDecimal("127.2550000"));

    private final JusoAddressClient juso = mock(JusoAddressClient.class);
    private final NaverGeocodingClient geocoding = mock(NaverGeocodingClient.class);
    private final AddressPlaceLookup lookup = new AddressPlaceLookup(juso, new UtmKCoordinateConverter(), geocoding,
            new UnbuiltLotLookup(geocoding, juso));

    @BeforeEach
    void setUp() {
        when(juso.search(anyString(), anyInt())).thenReturn(List.of());
        when(juso.coordinate(any())).thenReturn(Optional.empty());
        when(geocoding.geocode(anyString())).thenReturn(List.of());
    }

    @Nested
    class 건물이_있는_주소 {
        private static final String ROAD = "경기도 광주시 광주역8로 14";

        @Test
        void 같은_주소가_하나면_그_건물의_주소와_필지와_출입구_좌표로_정한다() {
            JusoAddress same = building(ROAD + " (역동)", "경기도 광주시 역동 28-3", 28);
            when(juso.search(ROAD, 5)).thenReturn(List.of(same, building(ROAD + "-1", "경기도 광주시 역동 29", 29)));
            when(juso.coordinate(same)).thenReturn(Optional.of(
                    new UtmKCoordinate(new BigDecimal("978000"), new BigDecimal("1935000"))));

            AddressPlace place = lookup.find(" " + ROAD + " ").place().orElseThrow();

            assertThat(place.address()).isEqualTo(same.roadAddress());
            assertThat(place.jibunAddress()).isEqualTo(same.jibunAddress());
            assertThat(place.pnu()).isEqualTo(same.pnu());
            assertThat(place.legalDongCode()).isEqualTo("4161010100");
            assertThat(place.coordinate().latitude()).isBetween(new BigDecimal("37"), new BigDecimal("38"));
        }

        @Test
        void 도로명과_건물번호가_같아도_적힌_시가_다르면_같은_주소가_아니다() {
            when(juso.search(ROAD, 5)).thenReturn(List.of(building("경기도 성남시 광주역8로 14", "경기도 성남시 역동 28", 28)));

            assertThat(lookup.find(ROAD).outcome()).isEqualTo(Outcome.NOT_FOUND);
        }

        @Test
        void 같은_주소가_여러_곳이면_정하지_않는다() {
            when(juso.search("경기도 광주역8로 14", 5)).thenReturn(List.of(building(ROAD, "경기도 광주시 역동 28", 28),
                    building("경기도 성남시 광주역8로 14", "경기도 성남시 역동 29", 29)));

            assertThat(lookup.find("경기도 광주역8로 14").outcome()).isEqualTo(Outcome.SEVERAL);
        }

        @Test
        void 출입구_좌표가_없으면_지도_검색이_돌려준_같은_도로명주소의_좌표를_쓴다() {
            when(juso.search(ROAD, 5)).thenReturn(List.of(building(ROAD, "경기도 광주시 역동 28", 28)));
            when(geocoding.geocode(ROAD)).thenReturn(List.of(new GeocodedAddress(ROAD + " 새집아파트", "", SPOT)));

            assertThat(lookup.find(ROAD).place()).map(AddressPlace::coordinate).contains(SPOT);
        }

        @Test
        void 지도_검색이_다른_주소만_돌려주면_좌표를_찾지_못한_것이다() {
            when(juso.search(ROAD, 5)).thenReturn(List.of(building(ROAD, "경기도 광주시 역동 28", 28)));
            when(geocoding.geocode(ROAD)).thenReturn(List.of(new GeocodedAddress("경기도 광주시 광주역8로 16", "", SPOT)));

            assertThat(lookup.find(ROAD).outcome()).isEqualTo(Outcome.NO_COORDINATE);
        }
    }

    @Nested
    class 건물이_없는_지번 {
        private static final String LOT = "경기도 광주시 역동 28-3";

        @Test
        void 지도_좌표와_같은_동_건물의_법정동코드로_필지를_정한다() {
            located(LOT);
            neighbors(building("경기도 광주시 역동로 1", "경기도 광주시 역동 100", 100));

            AddressPlaceResult result = lookup.find(LOT + " 일원");

            assertThat(result.place()).contains(new AddressPlace(LOT, LOT, "4161010100100280003", "4161010100", SPOT));
        }

        @Test
        void 번지_뒤에_붙은_말을_빼고_찾아_건물이_있으면_그_건물로_정한다() {
            JusoAddress same = new JusoAddress("경기도 광주시 역동로 7", LOT, "4161010100", "416103000001", false, 7, 0,
                    false, 28, 3);
            when(juso.search(LOT, 5)).thenReturn(List.of(same));
            when(geocoding.geocode("경기도 광주시 역동로 7")).thenReturn(List.of(
                    new GeocodedAddress("경기도 광주시 역동로 7", LOT, SPOT)));

            assertThat(lookup.find(LOT + " 일원").place()).map(AddressPlace::address).contains("경기도 광주시 역동로 7");
        }

        @Test
        void 지도_검색이_도로명주소도_답하면_건물이_있는_땅이라_정하지_않는다() {
            when(geocoding.geocode(LOT)).thenReturn(List.of(new GeocodedAddress("경기도 광주시 역동로 7", LOT, SPOT)));
            neighbors(building("경기도 광주시 역동로 1", "경기도 광주시 역동 100", 100));

            assertThat(lookup.find(LOT).outcome()).isEqualTo(Outcome.UNDETERMINED);
        }

        @Test
        void 도로명주소에_덧붙은_괄호_안의_지번은_건물_없는_지번으로_찾지_않는다() {
            String written = "경기도 광주시 역동로 14 (역동 28-3)";
            when(geocoding.geocode(anyString())).thenReturn(List.of(new GeocodedAddress("", LOT, SPOT)));
            neighbors(building("경기도 광주시 역동로 1", "경기도 광주시 역동 100", 100));

            assertThat(lookup.find(written).outcome()).isEqualTo(Outcome.NOT_FOUND);
        }

        @Test
        void 지도_검색이_이웃_번지로_답하면_없는_땅일_수_있어_정하지_않는다() {
            located("경기도 광주시 역동 28-4");
            neighbors(building("경기도 광주시 역동로 1", "경기도 광주시 역동 100", 100));

            assertThat(lookup.find(LOT).outcome()).isEqualTo(Outcome.NOT_FOUND);
        }

        @Test
        void 다른_시의_같은_이름_동에서_법정동코드를_읽지_않는다() {
            located(LOT);
            neighbors(building("경기도 성남시 역동로 1", "경기도 성남시 역동 100", 100));

            assertThat(lookup.find(LOT).outcome()).isEqualTo(Outcome.UNDETERMINED);
        }

        @Test
        void 같은_이름의_동이_여럿이면_법정동코드를_정하지_않는다() {
            located(LOT);
            JusoAddress other = new JusoAddress("경기도 광주시 역동로 3", "경기도 광주시 역동 101", "4161010200", "416103000001",
                    false, 3, 0, false, 101, 0);
            neighbors(building("경기도 광주시 역동로 1", "경기도 광주시 역동 100", 100), other);

            assertThat(lookup.find(LOT).outcome()).isEqualTo(Outcome.UNDETERMINED);
        }

        private void located(String jibunAddress) {
            when(geocoding.geocode(LOT)).thenReturn(List.of(new GeocodedAddress("", jibunAddress, SPOT)));
        }

        private void neighbors(JusoAddress... found) {
            when(juso.search("경기도 광주시 역동", 20)).thenReturn(List.of(found));
        }
    }

    @Test
    void 번지가_없는_동_이름만으로는_위치를_정하지_않는다() {
        assertThat(lookup.find("경기도 과천시 주암동").outcome()).isEqualTo(Outcome.NOT_FOUND);
    }

    @Test
    void 검색을_쓸_수_없는_것과_검색어가_잘못된_것을_구분한다() {
        when(juso.search("경기도 광주시 역동 1", 5)).thenThrow(new AddressLookupException("장애", true));
        when(juso.search("경기도 광주시 역동 2", 5)).thenThrow(new AddressLookupException("검색어 오류", false));

        assertThat(lookup.find("경기도 광주시 역동 1").outcome()).isEqualTo(Outcome.UNAVAILABLE);
        assertThat(lookup.find("경기도 광주시 역동 2").outcome()).isEqualTo(Outcome.NOT_FOUND);
    }

    private static JusoAddress building(String roadAddress, String jibunAddress, int lotNumber) {
        return new JusoAddress(roadAddress, jibunAddress, "4161010100", "416103000001", false, 14, 0, false, lotNumber,
                0);
    }
}
