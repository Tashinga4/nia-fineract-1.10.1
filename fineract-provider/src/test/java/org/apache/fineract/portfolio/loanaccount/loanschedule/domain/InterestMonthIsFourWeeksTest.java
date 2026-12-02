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
import static org.apache.fineract.portfolio.common.domain.PeriodFrequencyType.MONTHS;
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
import org.junit.jupiter.api.extension.ExtendWith;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.mockito.Mockito;
import org.springframework.test.util.ReflectionTestUtils;

/**
 * Nia "interest-month-is-four-weeks": a monthly flat rate counts 4 weeks as one month. 20% per month on an 8-week loan
 * is 40%, 15% per month is 30%; stock Fineract counts 52/12 weeks a month (36.92%).
 */
@ExtendWith({ WithSystemTimeZoneExtension.class, WithTenantContextExtension.class, WithSystemPropertyExtension.class })
public class InterestMonthIsFourWeeksTest {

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

    // product, principal, weekly(W)/every 3 days(D), repayments, % per month, expected total interest, down payment
    @ParameterizedTest
    @CsvSource({ "2H8W, 100, W, 8, 20, 40, 28", "2H8B, 100, D, 16, 20, 40, 28", "15H8, 100, W, 8, 15, 30, 26", "5H8B, 100, D, 16, 15, 30, 26",
            "2H8W, 90, W, 8, 20, 36, 25", "15H8, 965, W, 8, 15, 289.50, 251", "2H8B, 1000, D, 16, 20, 400, 280" })
    @WithSystemTimeZone(EUROPE_BERLIN_ID)
    @WithTenantContext(tenantTimeZoneId = EUROPE_BERLIN_ID)
    @WithSystemProperty(key = FLOATING_TIMEZONE_PROPERTY_KEY, value = "true")
    public void eightWeekHpProductsChargeTwoMonths(String product, BigDecimal principal, String step, int repayments, int ratePerMonth,
            BigDecimal expectedInterest, BigDecimal expectedDownPayment) {
        PeriodFrequencyType frequency = "W".equals(step) ? WEEKS : DAYS;
        int every = "W".equals(step) ? 1 : 3;
        Schedule on = generate(principal, frequency, every, repayments, ratePerMonth, MONTHS, BigDecimal.valueOf(20), true);

        assertThat(on.totalInterest()).as(product).isEqualByComparingTo(expectedInterest);
        assertThat(on.totalDue()).as(product).isEqualByComparingTo(principal.add(expectedInterest));
        assertThat(on.regular()).hasSize(repayments);
        assertThat(on.downPayment().subtract(expectedDownPayment).abs()).as(product).isLessThanOrEqualTo(BigDecimal.ONE);
    }

    @ParameterizedTest
    @CsvSource({ "W, 4, 20, 20", "W, 6, 20, 30", "D, 8, 20, 20", "D, 12, 25, 37.50", "W, 5, 25, 31.25" })
    @WithSystemTimeZone(EUROPE_BERLIN_ID)
    @WithTenantContext(tenantTimeZoneId = EUROPE_BERLIN_ID)
    @WithSystemProperty(key = FLOATING_TIMEZONE_PROPERTY_KEY, value = "true")
    public void monthlyRateWithoutDownPayment(String step, int repayments, int ratePerMonth, BigDecimal expectedInterest) {
        PeriodFrequencyType frequency = "W".equals(step) ? WEEKS : DAYS;
        int every = "W".equals(step) ? 1 : 3;
        Schedule on = generate(BigDecimal.valueOf(100), frequency, every, repayments, ratePerMonth, MONTHS, null, true);

        assertThat(on.totalInterest()).isEqualByComparingTo(expectedInterest);
        assertThat(on.regular()).hasSize(repayments);
    }

    @ParameterizedTest
    @CsvSource({ "W, 8, 20, 36.92", "W, 8, 15, 27.69" })
    @WithSystemTimeZone(EUROPE_BERLIN_ID)
    @WithTenantContext(tenantTimeZoneId = EUROPE_BERLIN_ID)
    @WithSystemProperty(key = FLOATING_TIMEZONE_PROPERTY_KEY, value = "true")
    public void settingOffKeepsStockMonthlyRate(String step, int repayments, int ratePerMonth, BigDecimal expectedInterest) {
        Schedule off = generate(BigDecimal.valueOf(100), WEEKS, 1, repayments, ratePerMonth, MONTHS, BigDecimal.valueOf(20), false);

        assertThat(off.totalInterest().subtract(expectedInterest).abs()).isLessThanOrEqualTo(new BigDecimal("0.05"));
    }

    @ParameterizedTest
    @CsvSource({ "W, 8, 20", "D, 16, 20", "W, 4, 15", "D, 8, 15", "W, 10, 20", "D, 20, 20" })
    @WithSystemTimeZone(EUROPE_BERLIN_ID)
    @WithTenantContext(tenantTimeZoneId = EUROPE_BERLIN_ID)
    @WithSystemProperty(key = FLOATING_TIMEZONE_PROPERTY_KEY, value = "true")
    public void wholeTermProductsAreUnchanged(String step, int repayments, int rate) {
        PeriodFrequencyType frequency = "W".equals(step) ? WEEKS : DAYS;
        int every = "W".equals(step) ? 1 : 3;
        Schedule off = generate(BigDecimal.valueOf(100), frequency, every, repayments, rate, WHOLE_TERM, BigDecimal.valueOf(20), false);
        Schedule on = generate(BigDecimal.valueOf(100), frequency, every, repayments, rate, WHOLE_TERM, BigDecimal.valueOf(20), true);

        assertThat(on.totalInterest()).isEqualByComparingTo(BigDecimal.valueOf(rate));
        assertThat(on.installments()).isEqualTo(off.installments());
    }

    private record Schedule(List<LoanScheduleModelPeriod> regular, BigDecimal downPayment, BigDecimal downPaymentInterest) {

        BigDecimal totalInterest() {
            return downPaymentInterest.add(regular.stream().map(LoanScheduleModelPeriod::interestDue).reduce(ZERO, BigDecimal::add));
        }

        BigDecimal totalDue() {
            return downPayment.add(regular.stream().map(p -> p.principalDue().add(p.interestDue())).reduce(ZERO, BigDecimal::add));
        }

        List<BigDecimal> installments() {
            return regular.stream().map(p -> p.principalDue().add(p.interestDue())).toList();
        }
    }

    private Schedule generate(BigDecimal principal, PeriodFrequencyType frequency, int repaymentEvery, int numberOfRepayments, int rate,
            PeriodFrequencyType rateFrequency, BigDecimal downPaymentPercentage, boolean fourWeekMonth) {
        // production settings: twice-weekly steps, spread remaining principal, even rounding, down payment incl. interest
        WorkingDays workingDays = new WorkingDays(MONDAY_TO_SATURDAY, MOVE_TO_NEXT_WORKING_DAY.getValue(), false, false);
        HolidayDetailDTO holidayDetailDTO = new HolidayDetailDTO(false, EMPTY_LIST, workingDays, false, false, true, true, true, true,
                fourWeekMonth);
        ApplicationCurrency dollarCurrency = new ApplicationCurrency("USD", "US Dollar", 2, 0, "currency.USD", "$");
        Money principalAmount = Money.of(fromApplicationCurrency(dollarCurrency), principal);
        BigDecimal ratePerPeriod = BigDecimal.valueOf(rate);
        BigDecimal annualNominalInterestRate = new AprCalculator().calculateFrom(rateFrequency, ratePerPeriod, numberOfRepayments,
                repaymentEvery, frequency);
        boolean downPayment = downPaymentPercentage != null;
        LoanApplicationTerms terms = LoanApplicationTerms.assembleFrom(dollarCurrency, repaymentEvery * numberOfRepayments, frequency,
                numberOfRepayments, repaymentEvery, frequency, null, INVALID, EQUAL_INSTALLMENTS, FLAT, ratePerPeriod, rateFrequency,
                annualNominalInterestRate, SAME_AS_REPAYMENT_PERIOD, false, principalAmount, MONDAY, null, null, null, null, null, null,
                null, Money.of(fromApplicationCurrency(dollarCurrency), ZERO), false, null, EMPTY_LIST, BigDecimal.valueOf(36_000L), null,
                DaysInMonthType.ACTUAL, DaysInYearType.ACTUAL, false, null, null, null, null, null, ZERO, 1, NONE, null, ZERO, EMPTY_LIST,
                true, 0, false, holidayDetailDTO, false, false, false, null, false, downPayment, downPaymentPercentage, downPayment,
                DISBURSEMENT_DATE, MONDAY, CUMULATIVE, LoanScheduleProcessingType.HORIZONTAL, null);
        MathContext mc = MoneyHelper.getMathContext();
        LoanScheduleModel model = generator.generate(mc, terms, new HashSet<>(), holidayDetailDTO);

        List<LoanScheduleModelPeriod> regular = model.getPeriods().stream().filter(p -> p.isRepaymentPeriod() && !p.isDownPaymentPeriod())
                .toList();
        BigDecimal dp = model.getPeriods().stream().filter(LoanScheduleModelPeriod::isDownPaymentPeriod)
                .map(p -> p.principalDue().add(p.interestDue())).reduce(ZERO, BigDecimal::add);
        BigDecimal dpInterest = model.getPeriods().stream().filter(LoanScheduleModelPeriod::isDownPaymentPeriod)
                .map(LoanScheduleModelPeriod::interestDue).reduce(ZERO, BigDecimal::add);
        return new Schedule(regular, dp, dpInterest);
    }
}
