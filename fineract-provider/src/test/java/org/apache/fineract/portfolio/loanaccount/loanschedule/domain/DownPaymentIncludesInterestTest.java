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
import java.math.RoundingMode;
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
import org.mockito.Mockito;
import org.springframework.test.util.ReflectionTestUtils;

/**
 * Nia "down-payment-includes-interest": the down payment is the percentage of principal + flat interest. On 100 at 15%
 * for the whole term with 20% down: 23 down (20 principal + 3 interest), then 8 x 11.50 (10 principal + 1.50 interest).
 */
@ExtendWith({ WithSystemTimeZoneExtension.class, WithTenantContextExtension.class, WithSystemPropertyExtension.class })
public class DownPaymentIncludesInterestTest {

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
    public void hp4bExampleFromTheScreenshot() {
        // HP4B: 100 at 15% whole term, 20% down, 8 repayments every 3 days
        Schedule on = generate(BigDecimal.valueOf(100), DAYS, 3, 8, 15, true);

        assertThat(on.downPaymentPrincipal()).isEqualByComparingTo("20");
        assertThat(on.downPaymentInterest()).isEqualByComparingTo("3");
        assertThat(on.regularPrincipal()).isEqualByComparingTo("80");
        assertThat(on.regularInterest()).isEqualByComparingTo("12");
        assertThat(on.regular()).hasSize(8);
        for (LoanScheduleModelPeriod period : on.regular()) {
            assertThat(period.interestDue()).isEqualByComparingTo("1.5");
        }
        // 11.50 per repayment, shared out as whole amounts: 12, 11, 12, 11 ...
        assertThat(on.installments()).containsExactly(12, 11, 12, 11, 12, 11, 12, 11);
        assertThat(on.totalDue()).isEqualByComparingTo("115");
    }

    @Test
    @WithSystemTimeZone(EUROPE_BERLIN_ID)
    @WithTenantContext(tenantTimeZoneId = EUROPE_BERLIN_ID)
    @WithSystemProperty(key = FLOATING_TIMEZONE_PROPERTY_KEY, value = "true")
    public void settingOffKeepsThePrincipalOnlyDownPayment() {
        Schedule off = generate(BigDecimal.valueOf(100), DAYS, 3, 8, 15, false);

        assertThat(off.downPaymentPrincipal()).isEqualByComparingTo("20");
        assertThat(off.downPaymentInterest()).isEqualByComparingTo("0");
        assertThat(off.regularInterest()).isEqualByComparingTo("15");
        assertThat(off.totalDue()).isEqualByComparingTo("115");
    }

    @Test
    @WithSystemTimeZone(EUROPE_BERLIN_ID)
    @WithTenantContext(tenantTimeZoneId = EUROPE_BERLIN_ID)
    @WithSystemProperty(key = FLOATING_TIMEZONE_PROPERTY_KEY, value = "true")
    public void twoH8bOnAThousand() {
        // 2H8B: 1000 at 20% whole term, 20% down, 16 repayments: 240 down, then 16 x 60
        Schedule on = generate(BigDecimal.valueOf(1000), DAYS, 3, 16, 20, true);

        assertThat(on.downPaymentPrincipal()).isEqualByComparingTo("200");
        assertThat(on.downPaymentInterest()).isEqualByComparingTo("40");
        assertThat(on.installments()).hasSize(16).allSatisfy(amount -> assertThat(amount).isEqualTo(60));
        assertThat(on.totalDue()).isEqualByComparingTo("1200");
    }

    @Test
    @WithSystemTimeZone(EUROPE_BERLIN_ID)
    @WithTenantContext(tenantTimeZoneId = EUROPE_BERLIN_ID)
    @WithSystemProperty(key = FLOATING_TIMEZONE_PROPERTY_KEY, value = "true")
    public void productsWithoutDownPaymentAreUnchanged() {
        Schedule off = generate(BigDecimal.valueOf(150), WEEKS, 1, 6, 20, null, false);
        Schedule on = generate(BigDecimal.valueOf(150), WEEKS, 1, 6, 20, null, true);

        assertThat(on.downPaymentInterest()).isEqualByComparingTo("0");
        assertThat(on.installments()).isEqualTo(off.installments());
        assertThat(on.regularInterest()).isEqualByComparingTo(off.regularInterest());
    }

    @ParameterizedTest
    @CsvSource({ "37, 4, 20", "55, 12, 20", "100, 8, 15", "100, 8, 20", "130, 6, 25", "150, 16, 20", "250, 8, 15", "333, 8, 20",
            "500, 16, 20", "1000, 12, 15", "1234, 6, 20", "2500, 16, 20" })
    @WithSystemTimeZone(EUROPE_BERLIN_ID)
    @WithTenantContext(tenantTimeZoneId = EUROPE_BERLIN_ID)
    @WithSystemProperty(key = FLOATING_TIMEZONE_PROPERTY_KEY, value = "true")
    public void downPaymentIsTwentyPercentOfTheTotalAndTotalsAreKept(BigDecimal principal, int numberOfRepayments, int rate) {
        Schedule off = generate(principal, DAYS, 3, numberOfRepayments, rate, false);
        Schedule on = generate(principal, DAYS, 3, numberOfRepayments, rate, true);

        BigDecimal totalInterest = off.downPaymentInterest().add(off.regularInterest());
        // same principal, same interest, same total as before - only the split changes
        assertThat(on.downPaymentPrincipal().add(on.regularPrincipal())).isEqualByComparingTo(principal);
        assertThat(on.downPaymentInterest().add(on.regularInterest())).isEqualByComparingTo(totalInterest);
        assertThat(on.totalDue()).isEqualByComparingTo(off.totalDue());
        assertThat(on.regular()).hasSize(numberOfRepayments);
        // down payment = 20% of (principal + interest), to the whole unit
        BigDecimal expectedDownPayment = principal.add(totalInterest).multiply(BigDecimal.valueOf(0.2)).setScale(0, RoundingMode.HALF_UP);
        assertThat(on.downPaymentPrincipal().add(on.downPaymentInterest()).subtract(expectedDownPayment).abs())
                .isLessThanOrEqualTo(BigDecimal.ONE);
        assertThat(on.downPaymentInterest()).isGreaterThan(ZERO);
        // repayments are whole amounts (all but the last) that differ by at most 1
        List<BigDecimal> amounts = on.regular().stream().map(p -> p.principalDue().add(p.interestDue())).toList();
        for (BigDecimal amount : amounts.subList(0, numberOfRepayments - 1)) {
            assertThat(amount.stripTrailingZeros().scale()).isLessThanOrEqualTo(0);
        }
        List<BigDecimal> wholeParts = amounts.stream().map(a -> a.setScale(0, RoundingMode.FLOOR)).toList();
        BigDecimal max = wholeParts.stream().reduce(BigDecimal::max).orElseThrow();
        BigDecimal min = wholeParts.stream().reduce(BigDecimal::min).orElseThrow();
        assertThat(max.subtract(min)).isLessThanOrEqualTo(BigDecimal.ONE);
        for (LoanScheduleModelPeriod period : on.regular()) {
            assertThat(period.principalDue()).isGreaterThan(ZERO);
        }
    }

    private record Schedule(List<LoanScheduleModelPeriod> regular, BigDecimal downPaymentPrincipal, BigDecimal downPaymentInterest) {

        BigDecimal regularPrincipal() {
            return regular.stream().map(LoanScheduleModelPeriod::principalDue).reduce(ZERO, BigDecimal::add);
        }

        BigDecimal regularInterest() {
            return regular.stream().map(LoanScheduleModelPeriod::interestDue).reduce(ZERO, BigDecimal::add);
        }

        BigDecimal totalDue() {
            return downPaymentPrincipal.add(downPaymentInterest).add(regularPrincipal()).add(regularInterest());
        }

        List<Integer> installments() {
            return regular.stream().map(p -> p.principalDue().add(p.interestDue()).setScale(0, RoundingMode.FLOOR).intValueExact())
                    .toList();
        }
    }

    private Schedule generate(BigDecimal principal, PeriodFrequencyType frequency, int repaymentEvery, int numberOfRepayments, int rate,
            boolean includesInterest) {
        return generate(principal, frequency, repaymentEvery, numberOfRepayments, rate, BigDecimal.valueOf(20), includesInterest);
    }

    private Schedule generate(BigDecimal principal, PeriodFrequencyType frequency, int repaymentEvery, int numberOfRepayments, int rate,
            BigDecimal downPaymentPercentage, boolean includesInterest) {
        // production settings: twice-weekly steps, spread remaining principal, even rounding all on
        WorkingDays workingDays = new WorkingDays(MONDAY_TO_SATURDAY, MOVE_TO_NEXT_WORKING_DAY.getValue(), false, false);
        HolidayDetailDTO holidayDetailDTO = new HolidayDetailDTO(false, EMPTY_LIST, workingDays, false, false, true, true, true,
                includesInterest);
        ApplicationCurrency dollarCurrency = new ApplicationCurrency("USD", "US Dollar", 2, 0, "currency.USD", "$");
        Money principalAmount = Money.of(fromApplicationCurrency(dollarCurrency), principal);
        BigDecimal wholeTermRate = BigDecimal.valueOf(rate);
        BigDecimal annualNominalInterestRate = new AprCalculator().calculateFrom(WHOLE_TERM, wholeTermRate, numberOfRepayments,
                repaymentEvery, frequency);
        boolean downPayment = downPaymentPercentage != null;
        LoanApplicationTerms terms = LoanApplicationTerms.assembleFrom(dollarCurrency, repaymentEvery * numberOfRepayments, frequency,
                numberOfRepayments, repaymentEvery, frequency, null, INVALID, EQUAL_INSTALLMENTS, FLAT, wholeTermRate, WHOLE_TERM,
                annualNominalInterestRate, SAME_AS_REPAYMENT_PERIOD, false, principalAmount, MONDAY, null, null, null, null, null, null,
                null, Money.of(fromApplicationCurrency(dollarCurrency), ZERO), false, null, EMPTY_LIST, BigDecimal.valueOf(36_000L), null,
                DaysInMonthType.ACTUAL, DaysInYearType.ACTUAL, false, null, null, null, null, null, ZERO, 1, NONE, null, ZERO, EMPTY_LIST,
                true, 0, false, holidayDetailDTO, false, false, false, null, false, downPayment, downPaymentPercentage, downPayment,
                DISBURSEMENT_DATE, MONDAY, CUMULATIVE, LoanScheduleProcessingType.HORIZONTAL, null);
        MathContext mc = MoneyHelper.getMathContext();
        LoanScheduleModel model = generator.generate(mc, terms, new HashSet<>(), holidayDetailDTO);

        List<LoanScheduleModelPeriod> regular = model.getPeriods().stream().filter(p -> p.isRepaymentPeriod() && !p.isDownPaymentPeriod())
                .toList();
        BigDecimal dpPrincipal = model.getPeriods().stream().filter(LoanScheduleModelPeriod::isDownPaymentPeriod)
                .map(LoanScheduleModelPeriod::principalDue).reduce(ZERO, BigDecimal::add);
        BigDecimal dpInterest = model.getPeriods().stream().filter(LoanScheduleModelPeriod::isDownPaymentPeriod)
                .map(LoanScheduleModelPeriod::interestDue).reduce(ZERO, BigDecimal::add);
        BigDecimal regularInterest = regular.stream().map(LoanScheduleModelPeriod::interestDue).reduce(ZERO, BigDecimal::add);
        assertThat(model.getTotalInterestCharged()).isEqualByComparingTo(dpInterest.add(regularInterest));
        return new Schedule(regular, dpPrincipal, dpInterest);
    }
}
