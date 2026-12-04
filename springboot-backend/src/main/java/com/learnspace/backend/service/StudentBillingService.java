package com.learnspace.backend.service;

import static com.learnspace.backend.repository.LegacyReadStore.Dataset.COURSES;
import static com.learnspace.backend.repository.LegacyReadStore.Dataset.ENROLLMENTS;
import static com.learnspace.backend.service.LegacyRecords.number;

import com.fasterxml.jackson.databind.JsonNode;
import com.learnspace.backend.dto.StudentDtos.BillingData;
import com.learnspace.backend.dto.StudentDtos.BillingProfile;
import com.learnspace.backend.dto.StudentDtos.BillingResponse;
import com.learnspace.backend.dto.StudentDtos.BillingSummary;
import com.learnspace.backend.dto.StudentDtos.BillingTransaction;
import com.learnspace.backend.dto.StudentDtos.RegisteredCourse;
import com.learnspace.backend.entity.Payment;
import com.learnspace.backend.repository.LegacyReadStore;
import com.learnspace.backend.repository.PaymentRepository;
import com.learnspace.backend.security.AccountPrincipal;
import java.math.BigDecimal;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.regex.Pattern;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

@Service
@ConditionalOnProperty(name = "learnspace.legacy.directory")
public class StudentBillingService {

    private static final String PAYMENT_UNAVAILABLE_MESSAGE =
            "Online payment is currently unavailable. Please contact the administrator for assistance.";
    private static final Pattern CURRENCY_CODE = Pattern.compile("[A-Za-z]{3}");

    private final LegacyReadStore store;
    private final PaymentRepository payments;

    public StudentBillingService(LegacyReadStore store, PaymentRepository payments) {
        this.store = store;
        this.payments = payments;
    }

    @Transactional(readOnly = true)
    public BillingResponse getBilling(AccountPrincipal student) {
        List<BillingTransaction> transactions = payments.findForStudent(student.id()).stream()
                .map(StudentBillingService::transaction)
                .toList();
        List<BillingTransaction> paid = transactions.stream()
                .filter(item -> "paid".equals(item.status())).toList();
        PaidAmount paidAmount = paidAmount(paid);

        Map<BigDecimal, JsonNode> coursesById = new HashMap<>();
        for (JsonNode course : store.read(COURSES)) {
            BigDecimal id = number(course.path("id"));
            if (id != null) {
                coursesById.put(id, course);
            }
        }
        List<RegisteredCourse> registeredCourses = new ArrayList<>();
        for (JsonNode enrollment : store.read(ENROLLMENTS)) {
            if (!LegacyRecords.belongsTo(enrollment, "user_id", "user_email", student)) {
                continue;
            }
            BigDecimal id = number(enrollment.path("course_id"));
            JsonNode course = id == null ? null : coursesById.get(id);
            JsonNode courseTitle = course == null ? null : course.get("title");
            String title = nonEmptyText(courseTitle);
            if (title == null) {
                title = nonEmptyText(enrollment.get("course_title"));
            }
            if (title == null) {
                title = "Course enrollment";
            }
            BigDecimal publicId = id == null || id.compareTo(BigDecimal.ZERO) == 0 ? null : id;
            registeredCourses.add(new RegisteredCourse(publicId, title, enrollment.get("enrolled_at")));
        }

        BillingData data = new BillingData(
                new BillingProfile(student.id(), value(student.name()), value(student.email())),
                registeredCourses,
                new BillingSummary(null, paidAmount.amount(), paidAmount.currency(), null, null),
                List.of(),
                transactions,
                List.of(),
                List.of(),
                false,
                PAYMENT_UNAVAILABLE_MESSAGE);
        return new BillingResponse(true, data);
    }

    private static BillingTransaction transaction(Payment payment) {
        BigDecimal amount = payment.getAmount();
        if (amount != null && amount.signum() < 0) {
            amount = null;
        }
        String currency = payment.getCurrency();
        currency = currency != null && CURRENCY_CODE.matcher(currency).matches()
                ? currency.toUpperCase(Locale.ROOT) : null;
        String status = payment.getStatus() == null || payment.getStatus().isEmpty()
                ? "pending" : payment.getStatus().toLowerCase(Locale.ROOT);
        if ("completed".equals(status)) {
            status = "paid";
        }
        String description = payment.getPlanName();
        if (description == null || description.isEmpty()) {
            description = "Payment";
        }
        return new BillingTransaction(payment.getId(), description, amount, currency,
                value(payment.getPaymentMethod()), value(payment.getTransactionId()), status, payment.getCreatedAt());
    }

    private static PaidAmount paidAmount(List<BillingTransaction> transactions) {
        if (transactions.isEmpty() || transactions.stream()
                .anyMatch(item -> item.amount() == null || item.currency() == null)) {
            return new PaidAmount(null, null);
        }
        Set<String> currencies = transactions.stream().map(BillingTransaction::currency)
                .collect(java.util.stream.Collectors.toSet());
        if (currencies.size() != 1) {
            return new PaidAmount(null, null);
        }
        BigDecimal total = transactions.stream().map(BillingTransaction::amount)
                .reduce(BigDecimal.ZERO, BigDecimal::add);
        return new PaidAmount(total, currencies.iterator().next());
    }

    private static String nonEmptyText(JsonNode value) {
        if (value == null || value.isNull()) {
            return null;
        }
        String text = value.asText();
        return text.isEmpty() ? null : text;
    }

    private static String value(String value) {
        return value == null ? "" : value;
    }

    private record PaidAmount(BigDecimal amount, String currency) {
    }
}
