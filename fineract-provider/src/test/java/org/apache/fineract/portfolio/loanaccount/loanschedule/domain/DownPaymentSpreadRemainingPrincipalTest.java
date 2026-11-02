/**
 * Licensed to the Apache Software Foundation (ASF) under one
 * or more contributor license agreements. See the NOTICE file
 * distributed with this work for additional information
 * regarding copyright ownership. The ASF licenses this file
 * to you under the Apache License, Version 2.0 (the
 * "License"); you may not use this file except in compliance
 * with the License. You may obtain a copy of the License at
 *
 * http://www.apache.org/licenses/LICENSE-2.0
 *
 * Unless required by applicable law or agreed to in writing,
 * software distributed under the License is distributed on an
 * "AS IS" BASIS, WITHOUT WARRANTIES OR CONDITIONS OF ANY
 * KIND, either express or implied. See the License for the
 * specific language governing permissions and limitations
 * under the License.
 */
package org.apache.fineract.portfolio.loanaccount.loanschedule.domain;

import static java.math.BigDecimal.ZERO;
import static java.util.Collections.EMPTY_LIST;
import static org.apache.fineract.organisation.monetary.domain.MonetaryCurrency.fromApplicationCurrency;
import static org.apache.fineract.organisation.workingdays.domain.RepaymentRescheduleType.MOVE_TO_NEXT_WORKING_DAY;
import static org.apache.fineract.portfolio.calendar.service.CalendarUtils.FLOATING_TIMEZONE_PROPERTY_KEY;
import static org.apache.fineract.portfolio.common.domain.DayOfWeekType.INVALID;
import static org.apache.fineract.portfolio.common.domain.PeriodFrequencyType.DAYS;
import static org.apache.fineract.portfolio.common.domain.PeriodFrequencyType.WEEKS;
import static org.apache.fineract.portfolio.common.domain.PeriodFrequencyType.WHOLE_TERM;
import static org.apache.fineract.portfolio.loanaccount.loanschedule.domain.LoanScheduleType.CUMULATIVE;
import static org.apache.fineract.portfolio.loanproduct.domain.AmortizationMethod.EQUAL_INSTALLMENTS;
import static org.apache.fineract.portfolio.loanproduct.domain.InterestCalculationPeriodMethod.SAME_AS_REPAYMENT_PERIOD;
import static org.apache.fineract.portfolio.loanproduct.domain.InterestMethod.FLAT;
import static org.apache.fineract.portfolio.loanproduct.domain.LoanPreClosureInterestCalculationStrategy.NONE;
import static org.apache.fineract.portfolio.loanproduct.domain.RepaymentStartDateType.DISBURSEMENT_DATE;
import static org.apache.fineract.util.TimeZoneConstants.EUROPE_BERLIN_ID;
import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.BDDMockito.given;

import java.math.BigDecimal;
import java.math.MathContext;
import java.time.LocalDate;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import org.apache.fineract.infrastructure.businessdate.domain.BusinessDateType;
import org.apache.fineract.infrastructure.configuration.domain.ConfigurationDomainService;
import org.apache.fineract.infrastructure.core.service.ThreadLocalContextUtil;
import org.apache.fineract.junit.context.WithTenantContext;
import org.apache.fineract.junit.context.WithTenantContextExtension;
import org.apache.fineract.junit.system.WithSystemProperty;
import org.apache.fineract.junit.system.WithSystemPropertyExtension;
import org.apache.fineract.junit.timezone.WithSystemTimeZone;
import org.apache.fineract.junit.timezone.WithSystemTimeZoneExtension;
import org.apache.fineract.organisation.monetary.domain.ApplicationCurrency;
import org.apache.fineract.organisation.monetary.domain.Money;
import org.apache.fineract.organisation.monetary.domain.MoneyHelper;
import org.apache.fineract.organisation.workingdays.domain.WorkingDays;
import org.apache.fineract.portfolio.common.domain.DaysInMonthType;
import org.apache.fineract.portfolio.common.domain.DaysInYearType;
import org.apache.fineract.portfolio.common.domain.PeriodFrequencyType;
import org.apache.fineract.portfolio.loanaccount.data.HolidayDetailDTO;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.junit.jupiter.params.provider.ValueSource;
import org.mockito.Mockito;
import org.springframework.test.util.ReflectionTestUtils;

/**
 * Nia down-payment products: a loan of 100 with a 20% down payment and 20% flat interest for the whole term must have
 * the configured number of regular repayments, sharing the remaining 80 of principal, and 20 of interest.
 */
@ExtendWith({ WithSystemTimeZoneExtension.class, WithTenantContextExtension.class, WithSystemPropertyExtension.class })
public class DownPaymentSpreadRemainingPrincipalTest {

    private static final String MONDAY_TO_SATURDAY = "FREQ=WEEKLY;INTERVAL=1;BYDAY=MO,TU,WE,TH,FR,SA";
    // Monday 12 October 2026
    private static final LocalDate MONDAY = LocalDate.of(2026, 10, 12);

    private final CumulativeFlatInterestLoanScheduleGenerator generator = new CumulativeFlatInterestLoanScheduleGenerator(
            new DefaultScheduledDateGenerator(), new DefaultPaymentPeriodsInOneYearCalculator());

    @BeforeEach
    public void setUp() {
        ConfigurationDomainService cds = Mockito.mock(ConfigurationDomainService.class);
        given(cds.getRoundingMode()).willReturn(6); // default

        MoneyHelper moneyHelper = new MoneyHelper();
        ReflectionTestUtils.setField(moneyHelper, "configurationDomainService", cds);
        moneyHelper.initialize();
        ThreadLocalContextUtil.setBusinessDates(new HashMap<>(Map.of(BusinessDateType.BUSINESS_DATE, MONDAY)));
    }

    @AfterEach
    public void tearDown() {
        ThreadLocalContextUtil.reset();
    }

    @Test
    @WithSystemTimeZone(EUROPE_BERLIN_ID)
    @WithTenantContext(tenantTimeZoneId = EUROPE_BERLIN_ID)
    @WithSystemProperty(key = FLOATING_TIMEZONE_PROPERTY_KEY, value = "true")
    public void settingOffKeepsTheShortStockSchedule() {
        // 2H8W today: installments are sized for 100, so the 80 left runs out after 6 of the 8 repayments
        Schedule schedule = generate(WEEKS, 1, 8, BigDecimal.valueOf(20), 1, false, false);

        assertThat(schedule.downPayment()).isEqualByComparingTo("20");
        assertThat(schedule.regular()).hasSize(6);
        assertThat(schedule.totalInterest()).isEqualByComparingTo("15");
    }

    @Test
    @WithSystemTimeZone(EUROPE_BERLIN_ID)
    @WithTenantContext(tenantTimeZoneId = EUROPE_BERLIN_ID)
    @WithSystemProperty(key = FLOATING_TIMEZONE_PROPERTY_KEY, value = "true")
    public void settingOnGivesAllConfiguredRepayments() {
        Schedule schedule = generate(WEEKS, 1, 8, BigDecimal.valueOf(20), 1, true, false);

        assertThat(schedule.downPayment()).isEqualByComparingTo("20");
        assertThat(schedule.regular()).hasSize(8);
        assertThat(schedule.regularPrincipal()).isEqualByComparingTo("80");
        assertThat(schedule.totalInterest()).isEqualByComparingTo("20");
        // every repayment is a whole amount (installments in multiples of 1), only the last one takes the remainder
        for (LoanScheduleModelPeriod period : schedule.regular().subList(0, 7)) {
            assertThat(period.principalDue().add(period.interestDue()).stripTrailingZeros().scale()).isLessThanOrEqualTo(0);
        }
    }

    @Test
    @WithSystemTimeZone(EUROPE_BERLIN_ID)
    @WithTenantContext(tenantTimeZoneId = EUROPE_BERLIN_ID)
    @WithSystemProperty(key = FLOATING_TIMEZONE_PROPERTY_KEY, value = "true")
    public void withoutRoundingThePrincipalIsSharedEqually() {
        Schedule schedule = generate(WEEKS, 1, 8, BigDecimal.valueOf(20), null, true, false);

        assertThat(schedule.regular()).hasSize(8);
        for (LoanScheduleModelPeriod period : schedule.regular()) {
            assertThat(period.principalDue()).isEqualByComparingTo("10");
            assertThat(period.interestDue()).isEqualByComparingTo("2.5");
        }
    }

    @Test
    @WithSystemTimeZone(EUROPE_BERLIN_ID)
    @WithTenantContext(tenantTimeZoneId = EUROPE_BERLIN_ID)
    @WithSystemProperty(key = FLOATING_TIMEZONE_PROPERTY_KEY, value = "true")
    public void roundingAlternatesInsteadOfShortLastRepayment() {
        // 2H8W / 2HB4 on 100: 12.50 due per repayment -> 13, 12, 13, 12 ... (was 13 x 7 and 9)
        Schedule schedule = generateEven(BigDecimal.valueOf(100), 8, BigDecimal.valueOf(20), 1, true);

        assertThat(schedule.installments()).containsExactly(13, 12, 13, 12, 13, 12, 13, 12);
        assertThat(schedule.regularPrincipal()).isEqualByComparingTo("80");
        assertThat(schedule.totalInterest()).isEqualByComparingTo("20");
    }

    @Test
    @WithSystemTimeZone(EUROPE_BERLIN_ID)
    @WithTenantContext(tenantTimeZoneId = EUROPE_BERLIN_ID)
    @WithSystemProperty(key = FLOATING_TIMEZONE_PROPERTY_KEY, value = "true")
    public void roundingIsSharedOutOverTheWholeSchedule() {
        // 2H8W on 250: 31.25 due per repayment -> the four quarters become two extra dollars, spread out (was 31 x 7 and 33)
        Schedule schedule = generateEven(BigDecimal.valueOf(250), 8, BigDecimal.valueOf(20), 1, true);

        assertThat(schedule.installments()).containsExactly(31, 32, 31, 31, 31, 32, 31, 31);
        assertThat(schedule.regularPrincipal()).isEqualByComparingTo("200");
        assertThat(schedule.totalInterest()).isEqualByComparingTo("50");
    }

    @ParameterizedTest
    @CsvSource({ "37, 4", "55, 12", "100, 8", "130, 6", "150, 16", "250, 8", "333, 8", "500, 16", "1000, 12", "1234, 6", "2500, 16" })
    @WithSystemTimeZone(EUROPE_BERLIN_ID)
    @WithTenantContext(tenantTimeZoneId = EUROPE_BERLIN_ID)
    @WithSystemProperty(key = FLOATING_TIMEZONE_PROPERTY_KEY, value = "true")
    public void repaymentsDifferByAtMostOneMultiple(BigDecimal principal, int numberOfRepayments) {
        Schedule schedule = generateEven(principal, numberOfRepayments, BigDecimal.valueOf(20), 1, true);

        List<BigDecimal> amounts = schedule.regular().stream().map(p -> p.principalDue().add(p.interestDue())).toList();
        for (BigDecimal amount : amounts.subList(0, numberOfRepayments - 1)) {
            assertThat(amount.stripTrailingZeros().scale()).isLessThanOrEqualTo(0);
        }
        List<BigDecimal> wholeParts = amounts.stream().map(a -> a.setScale(0, java.math.RoundingMode.FLOOR)).toList();
        BigDecimal max = wholeParts.stream().reduce(BigDecimal::max).orElseThrow();
        BigDecimal min = wholeParts.stream().reduce(BigDecimal::min).orElseThrow();
        assertThat(max.subtract(min)).isLessThanOrEqualTo(BigDecimal.ONE);
        assertThat(schedule.regularPrincipal().add(schedule.downPayment())).isEqualByComparingTo(principal);
    }

    @Test
    @WithSystemTimeZone(EUROPE_BERLIN_ID)
    @WithTenantContext(tenantTimeZoneId = EUROPE_BERLIN_ID)
    @WithSystemProperty(key = FLOATING_TIMEZONE_PROPERTY_KEY, value = "true")
    public void evenRoundingOffKeepsTheDownPaymentFixRounding() {
        // setting off: exactly the behaviour of the down-payment fix alone (13 x 7 and 9)
        Schedule schedule = generate(WEEKS, 1, 8, BigDecimal.valueOf(20), 1, true, false);

        assertThat(schedule.installments()).containsExactly(13, 13, 13, 13, 13, 13, 13, 9);
    }

    @Test
    @WithSystemTimeZone(EUROPE_BERLIN_ID)
    @WithTenantContext(tenantTimeZoneId = EUROPE_BERLIN_ID)
    @WithSystemProperty(key = FLOATING_TIMEZONE_PROPERTY_KEY, value = "true")
    public void productWithoutDownPaymentIsRoundedEvenly() {
        // WC4W on 150 (4 repayments, 20% flat): stock gives 46, 46, 46, 42; even rounding 45 x 4
        Schedule off = generate(BigDecimal.valueOf(150), WEEKS, 1, 4, null, 1, false, false);
        Schedule on = generateEven(BigDecimal.valueOf(150), 4, null, 1, false);

        assertThat(off.installments()).containsExactly(46, 46, 46, 42);
        assertThat(on.installments()).containsExactly(45, 45, 45, 45);
        assertThat(on.regularPrincipal()).isEqualByComparingTo("150");
        assertThat(on.totalInterest()).isEqualByComparingTo("30");
    }

    @Test
    @WithSystemTimeZone(EUROPE_BERLIN_ID)
    @WithTenantContext(tenantTimeZoneId = EUROPE_BERLIN_ID)
    @WithSystemProperty(key = FLOATING_TIMEZONE_PROPERTY_KEY, value = "true")
    public void eightRepaymentProductWithoutDownPaymentAlternates() {
        // G4WB-shaped on 150 (8 repayments, 20% flat): stock 23 x 7 and 19; even rounding 23, 22, 23, 22 ...
        Schedule off = generate(BigDecimal.valueOf(150), WEEKS, 1, 8, null, 1, false, false);
        Schedule on = generateEven(BigDecimal.valueOf(150), 8, null, 1, false);

        assertThat(off.installments()).containsExactly(23, 23, 23, 23, 23, 23, 23, 19);
        assertThat(on.installments()).containsExactly(23, 22, 23, 22, 23, 22, 23, 22);
        assertThat(on.regularPrincipal()).isEqualByComparingTo("150");
    }

    @ParameterizedTest
    @CsvSource({ "100, 4", "100, 5", "100, 6", "100, 10", "100, 12", "150, 5", "250, 8", "333, 6", "333, 10", "1000, 12", "1234, 20" })
    @WithSystemTimeZone(EUROPE_BERLIN_ID)
    @WithTenantContext(tenantTimeZoneId = EUROPE_BERLIN_ID)
    @WithSystemProperty(key = FLOATING_TIMEZONE_PROPERTY_KEY, value = "true")
    public void everyProductShapeStaysWithinOneMultipleAndKeepsItsTotals(BigDecimal principal, int numberOfRepayments) {
        Schedule off = generate(principal, WEEKS, 1, numberOfRepayments, null, 1, false, false);
        Schedule on = generateEven(principal, numberOfRepayments, null, 1, false);

        assertThat(on.regular()).hasSize(numberOfRepayments);
        assertThat(on.regularPrincipal()).isEqualByComparingTo(principal);
        assertThat(on.totalInterest()).isEqualByComparingTo(off.totalInterest());
        List<BigDecimal> amounts = on.regular().stream().map(p -> p.principalDue().add(p.interestDue())).toList();
        // whole amounts that differ by at most 1; only the last may carry the cents of a total that is not whole
        for (BigDecimal amount : amounts.subList(0, numberOfRepayments - 1)) {
            assertThat(amount.stripTrailingZeros().scale()).isLessThanOrEqualTo(0);
        }
        List<BigDecimal> wholeParts = amounts.stream().map(a -> a.setScale(0, java.math.RoundingMode.FLOOR)).toList();
        BigDecimal max = wholeParts.stream().reduce(BigDecimal::max).orElseThrow();
        BigDecimal min = wholeParts.stream().reduce(BigDecimal::min).orElseThrow();
        assertThat(max.subtract(min)).isLessThanOrEqualTo(BigDecimal.ONE);
    }

    @Test
    @WithSystemTimeZone(EUROPE_BERLIN_ID)
    @WithTenantContext(tenantTimeZoneId = EUROPE_BERLIN_ID)
    @WithSystemProperty(key = FLOATING_TIMEZONE_PROPERTY_KEY, value = "true")
    public void centsOfATotalThatIsNotWholeStayOnTheLastRepayment() {
        // 1234 over 20 repayments at 20%: 1480.80 due -> 74 x 19 and 74.80
        Schedule on = generateEven(BigDecimal.valueOf(1234), 20, null, 1, false);

        List<BigDecimal> amounts = on.regular().stream().map(p -> p.principalDue().add(p.interestDue())).toList();
        assertThat(amounts.subList(0, 19)).allSatisfy(a -> assertThat(a).isEqualByComparingTo("74"));
        assertThat(amounts.get(19)).isEqualByComparingTo("74.80");
    }

    @Test
    @WithSystemTimeZone(EUROPE_BERLIN_ID)
    @WithTenantContext(tenantTimeZoneId = EUROPE_BERLIN_ID)
    @WithSystemProperty(key = FLOATING_TIMEZONE_PROPERTY_KEY, value = "true")
    public void productsWithoutInstallmentMultipleAreUnchanged() {
        // G5WW / H6BW have no "installment in multiples of": they stay in cents whatever the setting
        Schedule off = generate(BigDecimal.valueOf(333), WEEKS, 1, 5, null, null, false, false);
        Schedule on = generateEven(BigDecimal.valueOf(333), 5, null, null, false);

        for (int i = 0; i < 5; i++) {
            assertThat(on.regular().get(i).principalDue()).isEqualByComparingTo(off.regular().get(i).principalDue());
            assertThat(on.regular().get(i).interestDue()).isEqualByComparingTo(off.regular().get(i).interestDue());
        }
    }

    @ParameterizedTest
    @ValueSource(ints = { 4, 6, 8, 12, 16 })
    @WithSystemTimeZone(EUROPE_BERLIN_ID)
    @WithTenantContext(tenantTimeZoneId = EUROPE_BERLIN_ID)
    @WithSystemProperty(key = FLOATING_TIMEZONE_PROPERTY_KEY, value = "true")
    public void everyNiaRepaymentCountIsKept(int numberOfRepayments) {
        Schedule schedule = generate(WEEKS, 1, numberOfRepayments, BigDecimal.valueOf(20), 1, true, false);

        assertThat(schedule.regular()).hasSize(numberOfRepayments);
        assertThat(schedule.regularPrincipal()).isEqualByComparingTo("80");
        assertThat(schedule.totalInterest()).isEqualByComparingTo("20");
    }

    @ParameterizedTest
    @CsvSource({ "37, 4", "37, 16", "55, 12", "100, 12", "130, 6", "150, 16", "250, 12", "333, 8", "500, 16", "1000, 12", "1234, 6",
            "2500, 16" })
    @WithSystemTimeZone(EUROPE_BERLIN_ID)
    @WithTenantContext(tenantTimeZoneId = EUROPE_BERLIN_ID)
    @WithSystemProperty(key = FLOATING_TIMEZONE_PROPERTY_KEY, value = "true")
    public void anyLoanAmountKeepsTheRepaymentCount(BigDecimal principal, int numberOfRepayments) {
        Schedule schedule = generate(principal, WEEKS, 1, numberOfRepayments, BigDecimal.valueOf(20), 1, true, false);

        assertThat(schedule.regular()).hasSize(numberOfRepayments);
        assertThat(schedule.regularPrincipal().add(schedule.downPayment())).isEqualByComparingTo(principal);
        // 20% flat for the whole term on the full amount, up to the cent rounding of each installment's interest
        BigDecimal expectedInterest = principal.multiply(BigDecimal.valueOf(0.2));
        assertThat(schedule.totalInterest().subtract(expectedInterest).abs())
                .isLessThanOrEqualTo(BigDecimal.valueOf(0.01).multiply(BigDecimal.valueOf(numberOfRepayments)));
        // all repayments but the last are whole amounts
        for (LoanScheduleModelPeriod period : schedule.regular().subList(0, numberOfRepayments - 1)) {
            assertThat(period.principalDue().add(period.interestDue()).stripTrailingZeros().scale()).isLessThanOrEqualTo(0);
        }
    }

    @Test
    @WithSystemTimeZone(EUROPE_BERLIN_ID)
    @WithTenantContext(tenantTimeZoneId = EUROPE_BERLIN_ID)
    @WithSystemProperty(key = FLOATING_TIMEZONE_PROPERTY_KEY, value = "true")
    public void twiceWeeklyDownPaymentProductKeepsItsRepaymentsAndPairs() {
        // 2HB4 with both Nia settings: every 3 working days, 8 repayments, 20% down payment
        Schedule schedule = generate(DAYS, 3, 8, BigDecimal.valueOf(20), 1, true, true);

        assertThat(schedule.regular()).hasSize(8);
        assertThat(schedule.regularPrincipal()).isEqualByComparingTo("80");
        assertThat(schedule.totalInterest()).isEqualByComparingTo("20");
        // Monday disbursement: Thu, Mon, Thu, Mon...
        for (int i = 0; i < 8; i++) {
            assertThat(schedule.regular().get(i).periodDueDate().getDayOfWeek().getValue()).isEqualTo(i % 2 == 0 ? 4 : 1);
        }
    }

    @Test
    @WithSystemTimeZone(EUROPE_BERLIN_ID)
    @WithTenantContext(tenantTimeZoneId = EUROPE_BERLIN_ID)
    @WithSystemProperty(key = FLOATING_TIMEZONE_PROPERTY_KEY, value = "true")
    public void productsWithoutDownPaymentAreUnchanged() {
        Schedule off = generate(WEEKS, 1, 6, null, 1, false, false);
        Schedule on = generate(WEEKS, 1, 6, null, 1, true, false);

        assertThat(on.downPayment()).isEqualByComparingTo("0");
        assertThat(on.regular()).hasSize(6);
        assertThat(on.totalInterest()).isEqualByComparingTo("20");
        for (int i = 0; i < 6; i++) {
            assertThat(on.regular().get(i).principalDue()).isEqualByComparingTo(off.regular().get(i).principalDue());
            assertThat(on.regular().get(i).interestDue()).isEqualByComparingTo(off.regular().get(i).interestDue());
            assertThat(on.regular().get(i).periodDueDate()).isEqualTo(off.regular().get(i).periodDueDate());
        }
    }

    private record Schedule(List<LoanScheduleModelPeriod> regular, BigDecimal downPayment, BigDecimal totalInterest) {

        BigDecimal regularPrincipal() {
            return regular.stream().map(LoanScheduleModelPeriod::principalDue).reduce(ZERO, BigDecimal::add);
        }

        /** Each repayment (principal + interest) as a whole number; only for schedules of whole amounts. */
        List<Integer> installments() {
            return regular.stream().map(p -> p.principalDue().add(p.interestDue()).intValueExact()).toList();
        }
    }

    private Schedule generate(PeriodFrequencyType frequency, int repaymentEvery, int numberOfRepayments, BigDecimal downPaymentPercentage,
            Integer inMultiplesOf, boolean spreadRemainingPrincipal, boolean stepsInWorkingDays) {
        return generate(BigDecimal.valueOf(100L), frequency, repaymentEvery, numberOfRepayments, downPaymentPercentage, inMultiplesOf,
                spreadRemainingPrincipal, stepsInWorkingDays);
    }

    private Schedule generate(BigDecimal principal, PeriodFrequencyType frequency, int repaymentEvery, int numberOfRepayments,
            BigDecimal downPaymentPercentage, Integer inMultiplesOf, boolean spreadRemainingPrincipal, boolean stepsInWorkingDays) {
        return generate(principal, frequency, repaymentEvery, numberOfRepayments, downPaymentPercentage, inMultiplesOf,
                spreadRemainingPrincipal, stepsInWorkingDays, false);
    }

    /** With the "even-installment-rounding" setting on. */
    private Schedule generateEven(BigDecimal principal, int numberOfRepayments, BigDecimal downPaymentPercentage, Integer inMultiplesOf,
            boolean spreadRemainingPrincipal) {
        return generate(principal, WEEKS, 1, numberOfRepayments, downPaymentPercentage, inMultiplesOf, spreadRemainingPrincipal, false,
                true);
    }

    private Schedule generate(BigDecimal principal, PeriodFrequencyType frequency, int repaymentEvery, int numberOfRepayments,
            BigDecimal downPaymentPercentage, Integer inMultiplesOf, boolean spreadRemainingPrincipal, boolean stepsInWorkingDays,
            boolean evenRounding) {
        WorkingDays workingDays = new WorkingDays(MONDAY_TO_SATURDAY, MOVE_TO_NEXT_WORKING_DAY.getValue(), false, false);
        HolidayDetailDTO holidayDetailDTO = new HolidayDetailDTO(false, EMPTY_LIST, workingDays, false, false, stepsInWorkingDays,
                spreadRemainingPrincipal, evenRounding);
        LoanApplicationTerms terms = terms(principal, frequency, repaymentEvery, numberOfRepayments, downPaymentPercentage, inMultiplesOf,
                holidayDetailDTO);
        MathContext mc = MoneyHelper.getMathContext();
        LoanScheduleModel model = generator.generate(mc, terms, new HashSet<>(), holidayDetailDTO);

        List<LoanScheduleModelPeriod> regular = model.getPeriods().stream().filter(p -> p.isRepaymentPeriod() && !p.isDownPaymentPeriod())
                .toList();
        BigDecimal downPayment = model.getPeriods().stream().filter(LoanScheduleModelPeriod::isDownPaymentPeriod)
                .map(LoanScheduleModelPeriod::principalDue).reduce(ZERO, BigDecimal::add);
        BigDecimal totalInterest = regular.stream().map(LoanScheduleModelPeriod::interestDue).reduce(ZERO, BigDecimal::add);
        return new Schedule(regular, downPayment, totalInterest);
    }

    private LoanApplicationTerms terms(BigDecimal principal, PeriodFrequencyType frequency, int repaymentEvery, int numberOfRepayments,
            BigDecimal downPaymentPercentage, Integer inMultiplesOf, HolidayDetailDTO holidayDetailDTO) {
        ApplicationCurrency dollarCurrency = new ApplicationCurrency("USD", "US Dollar", 2, 0, "currency.USD", "$");
        Money principalAmount = Money.of(fromApplicationCurrency(dollarCurrency), principal);
        BigDecimal wholeTermRate = BigDecimal.valueOf(20);
        BigDecimal annualNominalInterestRate = new AprCalculator().calculateFrom(WHOLE_TERM, wholeTermRate, numberOfRepayments,
                repaymentEvery, frequency);
        boolean downPayment = downPaymentPercentage != null;
        return LoanApplicationTerms.assembleFrom(dollarCurrency, repaymentEvery * numberOfRepayments, frequency, numberOfRepayments,
                repaymentEvery, frequency, null, INVALID, EQUAL_INSTALLMENTS, FLAT, wholeTermRate, WHOLE_TERM, annualNominalInterestRate,
                SAME_AS_REPAYMENT_PERIOD, false, principalAmount, MONDAY, null, null, null, null, null, null, null,
                Money.of(fromApplicationCurrency(dollarCurrency), ZERO), false, null, EMPTY_LIST, BigDecimal.valueOf(36_000L), null,
                DaysInMonthType.ACTUAL, DaysInYearType.ACTUAL, false, null, null, null, null, null, ZERO, inMultiplesOf, NONE, null, ZERO,
                EMPTY_LIST, true, 0, false, holidayDetailDTO, false, false, false, null, false, downPayment, downPaymentPercentage,
                downPayment, DISBURSEMENT_DATE, MONDAY, false, CUMULATIVE, LoanScheduleProcessingType.HORIZONTAL);
    }
}
