package com.toadzip.backend.feedback.service;

import com.toadzip.backend.global.response.AdminPage;
import com.toadzip.backend.feedback.domain.Feedback;
import com.toadzip.backend.feedback.domain.FeedbackStatus;
import com.toadzip.backend.feedback.dto.FeedbackStatusCounts;
import com.toadzip.backend.feedback.dto.FeedbackSummary;
import com.toadzip.backend.feedback.repository.FeedbackRepository;
import com.toadzip.backend.feedback.repository.FeedbackRepository.StatusCount;
import com.toadzip.backend.feedback.repository.FeedbackTargetRepository;
import com.toadzip.backend.feedback.repository.FeedbackTargetRepository.Target;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.function.Function;
import java.util.stream.Collectors;
import org.springframework.data.domain.PageRequest;
import org.springframework.data.domain.Sort;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

@Service
@Transactional(readOnly = true)
@PreAuthorize("hasRole('ADMIN')")
public class AdminFeedbackQueryService {

    private final FeedbackRepository repository;
    private final FeedbackTargetRepository targets;

    public AdminFeedbackQueryService(FeedbackRepository repository, FeedbackTargetRepository targets) {
        this.repository = repository;
        this.targets = targets;
    }

    public AdminPage<FeedbackSummary> search(String keyword, FeedbackStatus status, int page, int size) {
        String searchPattern = pattern(keyword);
        long total = repository.countMatching(searchPattern, status);
        int totalPages = Math.toIntExact((total + size - 1) / size);
        List<FeedbackSummary> items = items(searchPattern, status, page, size, total);
        return new AdminPage<>(items, page, (long) page + 1 < totalPages, total, totalPages);
    }

    public FeedbackStatusCounts counts(String keyword) {
        Map<FeedbackStatus, Long> counts = repository.countByStatus(pattern(keyword)).stream()
                .collect(Collectors.toMap(StatusCount::getStatus, StatusCount::getCount));
        return FeedbackStatusCounts.from(counts);
    }

    private List<FeedbackSummary> items(String searchPattern, FeedbackStatus status, int page, int size, long total) {
        if ((long) page * size >= total) {
            return List.of();
        }
        Sort sort = Sort.by(Sort.Direction.DESC, "createdAt", "id");
        List<Feedback> result = repository.search(searchPattern, status, PageRequest.of(page, size, sort));
        Function<Feedback, Target> found = targets.targets(result);
        return result.stream().map(feedback -> FeedbackSummary.from(feedback, found.apply(feedback))).toList();
    }

    private String pattern(String keyword) {
        return "%" + keyword.toLowerCase(Locale.ROOT).replace("!", "!!").replace("%", "!%").replace("_", "!_") + "%";
    }
}
