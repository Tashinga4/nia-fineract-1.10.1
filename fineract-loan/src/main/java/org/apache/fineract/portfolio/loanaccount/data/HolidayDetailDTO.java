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
package org.apache.fineract.portfolio.loanaccount.data;

import java.util.List;
import org.apache.fineract.organisation.holiday.domain.Holiday;
import org.apache.fineract.organisation.workingdays.domain.WorkingDays;

public class HolidayDetailDTO {

    final boolean isHolidayEnabled;
    final List<Holiday> holidays;
    final WorkingDays workingDays;
    final boolean allowTransactionsOnHoliday;
    final boolean allowTransactionsOnNonWorkingDay;
    final boolean repaymentStepsInWorkingDays;
    final boolean downPaymentSpreadRemainingPrincipal;
    final boolean evenInstallmentRounding;
    final boolean downPaymentIncludesInterest;
    final boolean interestMonthIsFourWeeks;

    public HolidayDetailDTO(final boolean isHolidayEnabled, final List<Holiday> holidays, final WorkingDays workingDays) {
        this(isHolidayEnabled, holidays, workingDays, false, false, false);
    }

    public HolidayDetailDTO(final boolean isHolidayEnabled, final List<Holiday> holidays, final WorkingDays workingDays,
            final boolean allowTransactionsOnHoliday, final boolean allowTransactionsOnNonWorkingDay) {
        this(isHolidayEnabled, holidays, workingDays, allowTransactionsOnHoliday, allowTransactionsOnNonWorkingDay, false);
    }

    public HolidayDetailDTO(final boolean isHolidayEnabled, final List<Holiday> holidays, final WorkingDays workingDays,
            final boolean allowTransactionsOnHoliday, final boolean allowTransactionsOnNonWorkingDay,
            final boolean repaymentStepsInWorkingDays) {
        this(isHolidayEnabled, holidays, workingDays, allowTransactionsOnHoliday, allowTransactionsOnNonWorkingDay,
                repaymentStepsInWorkingDays, false);
    }

    public HolidayDetailDTO(final boolean isHolidayEnabled, final List<Holiday> holidays, final WorkingDays workingDays,
            final boolean allowTransactionsOnHoliday, final boolean allowTransactionsOnNonWorkingDay,
            final boolean repaymentStepsInWorkingDays, final boolean downPaymentSpreadRemainingPrincipal) {
        this(isHolidayEnabled, holidays, workingDays, allowTransactionsOnHoliday, allowTransactionsOnNonWorkingDay,
                repaymentStepsInWorkingDays, downPaymentSpreadRemainingPrincipal, false);
    }

    public HolidayDetailDTO(final boolean isHolidayEnabled, final List<Holiday> holidays, final WorkingDays workingDays,
            final boolean allowTransactionsOnHoliday, final boolean allowTransactionsOnNonWorkingDay,
            final boolean repaymentStepsInWorkingDays, final boolean downPaymentSpreadRemainingPrincipal,
            final boolean evenInstallmentRounding) {
        this(isHolidayEnabled, holidays, workingDays, allowTransactionsOnHoliday, allowTransactionsOnNonWorkingDay,
                repaymentStepsInWorkingDays, downPaymentSpreadRemainingPrincipal, evenInstallmentRounding, false);
    }

    public HolidayDetailDTO(final boolean isHolidayEnabled, final List<Holiday> holidays, final WorkingDays workingDays,
            final boolean allowTransactionsOnHoliday, final boolean allowTransactionsOnNonWorkingDay,
            final boolean repaymentStepsInWorkingDays, final boolean downPaymentSpreadRemainingPrincipal,
            final boolean evenInstallmentRounding, final boolean downPaymentIncludesInterest) {
        this(isHolidayEnabled, holidays, workingDays, allowTransactionsOnHoliday, allowTransactionsOnNonWorkingDay,
                repaymentStepsInWorkingDays, downPaymentSpreadRemainingPrincipal, evenInstallmentRounding, downPaymentIncludesInterest,
                false);
    }

    public HolidayDetailDTO(final boolean isHolidayEnabled, final List<Holiday> holidays, final WorkingDays workingDays,
            final boolean allowTransactionsOnHoliday, final boolean allowTransactionsOnNonWorkingDay,
            final boolean repaymentStepsInWorkingDays, final boolean downPaymentSpreadRemainingPrincipal,
            final boolean evenInstallmentRounding, final boolean downPaymentIncludesInterest, final boolean interestMonthIsFourWeeks) {
        this.isHolidayEnabled = isHolidayEnabled;
        this.holidays = holidays;
        this.workingDays = workingDays;
        this.allowTransactionsOnHoliday = allowTransactionsOnHoliday;
        this.allowTransactionsOnNonWorkingDay = allowTransactionsOnNonWorkingDay;
        this.repaymentStepsInWorkingDays = repaymentStepsInWorkingDays;
        this.downPaymentSpreadRemainingPrincipal = downPaymentSpreadRemainingPrincipal;
        this.evenInstallmentRounding = evenInstallmentRounding;
        this.downPaymentIncludesInterest = downPaymentIncludesInterest;
        this.interestMonthIsFourWeeks = interestMonthIsFourWeeks;
    }

    public boolean isHolidayEnabled() {
        return this.isHolidayEnabled;
    }

    public List<Holiday> getHolidays() {
        return this.holidays;
    }

    public WorkingDays getWorkingDays() {
        return this.workingDays;
    }

    public boolean isAllowTransactionsOnHoliday() {
        return this.allowTransactionsOnHoliday;
    }

    public boolean isAllowTransactionsOnNonWorkingDay() {
        return this.allowTransactionsOnNonWorkingDay;
    }

    /**
     * True when the "repayment-steps-in-working-days" configuration is enabled: products repaying every N days count
     * those N days in working days only.
     */
    public boolean isRepaymentStepsInWorkingDays() {
        return this.repaymentStepsInWorkingDays;
    }

    /**
     * True when the "down-payment-spread-remaining-principal" configuration is enabled: on loans with a down payment,
     * the principal left after the down payment is spread over all the configured repayments.
     */
    public boolean isDownPaymentSpreadRemainingPrincipal() {
        return this.downPaymentSpreadRemainingPrincipal;
    }

    /**
     * True when the "even-installment-rounding" configuration is enabled: on flat-interest loans rounded to an
     * installment multiple, the rounding is shared out over the schedule (13, 12, 13, 12 ...) instead of every
     * installment being rounded the same way and the last one taking the difference.
     */
    public boolean isEvenInstallmentRounding() {
        return this.evenInstallmentRounding;
    }

    /**
     * True when the "down-payment-includes-interest" configuration is enabled: on flat-interest loans with a down
     * payment, the down payment is the percentage of the whole amount to repay (principal + interest), not of the
     * principal only.
     */
    public boolean isDownPaymentIncludesInterest() {
        return this.downPaymentIncludesInterest;
    }

    /**
     * True when the "interest-month-is-four-weeks" configuration is enabled: on flat-interest loans with a monthly rate
     * that repay weekly or every N days, a month counts as 4 weeks (20% per month on 8 weeks = 40%).
     */
    public boolean isInterestMonthIsFourWeeks() {
        return this.interestMonthIsFourWeeks;
    }
}
