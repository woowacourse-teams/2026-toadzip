package com.toadzip.backend.housing.domain;

import static com.toadzip.backend.TestInstants.FIXED_NOW;
import static org.junit.jupiter.api.Assertions.assertDoesNotThrow;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertAll;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.lang.reflect.Method;
import java.math.BigDecimal;
import java.time.LocalDate;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;

class HousingComplexTest {

    @Test
    void 미확인_세대수는_나중에_보완하거나_다시_비울_수_있다() {
        HousingComplex complex = createHousingComplex(validStringFields(), createAddress(), null, null, 0, 0);
        assertEquals(null, complex.getTotalHouseholdCount());
        complex.reviseByAdmin(createHousingComplex(validStringFields(), createAddress(), 500, null, 0, 0), FIXED_NOW);
        assertEquals(500, complex.getTotalHouseholdCount());
        complex.reviseByAdmin(createHousingComplex(validStringFields(), createAddress(), null, null, 0, 0), FIXED_NOW);
        assertEquals(null, complex.getTotalHouseholdCount());
        assertEquals(FIXED_NOW, complex.getAdminUpdatedAt());
    }

    @Test
    void 공급유형별_단지를_생성한다() {
        Address address = createAddress();
        LocalDate completionDate = LocalDate.of(2020, 6, 30);
        Method createMethod = assertDoesNotThrow(
                () -> HousingComplex.class.getDeclaredMethod(
                        "create",
                        String.class,
                        String.class,
                        String.class,
                        Address.class,
                        Integer.class,
                        String.class,
                        LocalDate.class,
                        String.class,
                        String.class,
                        String.class,
                        Boolean.class,
                        Integer.class,
                        String.class,
                        Integer.class
                )
        );

        HousingComplex housingComplex = assertDoesNotThrow(
                () -> (HousingComplex) createMethod.invoke(
                        null,
                        "두꺼비 행복주택",
                        "source-complex-id",
                        "행복주택",
                        address,
                        500,
                        "LH",
                        completionDate,
                        "개별난방",
                        "아파트",
                        "계단식",
                        true,
                        420,
                        "https://example.com/complex.png",
                        25
                )
        );

        assertEquals("두꺼비 행복주택", housingComplex.getName());
        assertEquals("source-complex-id", housingComplex.getSourceComplexIdentifier());
        assertEquals("행복주택", housingComplex.getSupplyType());
        assertEquals(address, housingComplex.getAddress());
        assertEquals(500, housingComplex.getTotalHouseholdCount());
        assertEquals("LH", housingComplex.getProvider());
        assertEquals(completionDate, housingComplex.getCompletionDate());
        assertEquals("개별난방", housingComplex.getHeatingType());
        assertEquals("아파트", housingComplex.getHousingType());
        assertEquals("계단식", housingComplex.getCorridorType());
        assertTrue(housingComplex.getElevatorInstalled());
        assertEquals(420, housingComplex.getParkingSpaceCount());
        assertEquals("https://example.com/complex.png", housingComplex.getImageUrl());
        assertEquals(25, housingComplex.getRecentOneYearMoveOutCount());
    }

    @ParameterizedTest
    @ValueSource(ints = {0, 1, 2, 3})
    void 단지의_필수_문자열_정보는_비어_있을_수_없다(int blankFieldIndex) {
        String[] fields = {
                "두꺼비 행복주택",
                "source-complex-id",
                "행복주택",
                "LH",
                "개별난방",
                "아파트",
                "계단식"
        };
        fields[blankFieldIndex] = " ";

        assertThrows(
                IllegalArgumentException.class,
                () -> createHousingComplex(
                        fields,
                        createAddress(),
                        500,
                        LocalDate.of(2020, 6, 30),
                        420,
                        25
                )
        );
    }

    @Test
    void 주소는_필수다() {
        String[] fields = validStringFields();

        assertThrows(
                IllegalArgumentException.class,
                () -> createHousingComplex(fields, null, 500, LocalDate.of(2020, 6, 30), 420, 25)
        );
    }

    @Test
    void 선택_정보가_없어도_단지를_생성한다() {
        String[] fields = validStringFields();

        assertDoesNotThrow(() -> HousingComplex.create(
                fields[0], fields[1], fields[2], createAddress(), 500, fields[3],
                null, null, null, null, null, 420, null, null
        ));
    }

    @Test
    void 세대수와_주차대수와_퇴거자수는_음수일_수_없다() {
        String[] fields = validStringFields();
        LocalDate completionDate = LocalDate.of(2020, 6, 30);

        assertAll(
                () -> assertThrows(
                        IllegalArgumentException.class,
                        () -> createHousingComplex(fields, createAddress(), -1, completionDate, 420, 25)
                ),
                () -> assertThrows(
                        IllegalArgumentException.class,
                        () -> createHousingComplex(fields, createAddress(), 500, completionDate, -1, 25)
                ),
                () -> assertThrows(
                        IllegalArgumentException.class,
                        () -> createHousingComplex(fields, createAddress(), 500, completionDate, 420, -1)
                )
        );
    }

    private HousingComplex createHousingComplex(
            String[] fields,
            Address address,
            Integer totalHouseholdCount,
            LocalDate completionDate,
            int parkingSpaceCount,
            Integer recentOneYearMoveOutCount
    ) {
        return HousingComplex.create(
                fields[0],
                fields[1],
                fields[2],
                address,
                totalHouseholdCount,
                fields[3],
                completionDate,
                fields[4],
                fields[5],
                fields[6],
                true,
                parkingSpaceCount,
                "https://example.com/complex.png",
                recentOneYearMoveOutCount
        );
    }

    private String[] validStringFields() {
        return new String[]{
                "두꺼비 행복주택",
                "source-complex-id",
                "행복주택",
                "LH",
                "개별난방",
                "아파트",
                "계단식"
        };
    }

    private Address createAddress() {
        return Address.create(
                "서울특별시 중구 세종대로 110",
                "1114010100100010000",
                "1114010100",
                "11",
                "11140",
                new BigDecimal("37.5665"),
                new BigDecimal("126.9780")
        );
    }
}
