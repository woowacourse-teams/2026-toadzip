package com.toadzip.backend.ingest.refinement.service;

import com.toadzip.backend.housing.domain.AgencyCode;
import com.toadzip.backend.ingest.refinement.domain.RefinementOutcome;
import com.toadzip.backend.writeownership.service.WriteOwnershipGuard;
import com.toadzip.backend.ingest.refinement.repository.AnnouncementRefinementFailureStore;
import java.time.Clock;
import java.util.function.Function;
import java.util.function.UnaryOperator;
import org.springframework.stereotype.Component;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.TransactionDefinition;
import org.springframework.transaction.support.TransactionTemplate;

/** 원천을 정제하는 실행 하나를 시작한다. 정제 규칙은 기관 정제기가, 원천별 트랜잭션·실패 기록은 여기가 맡는다. */
@Component
public class SourceRefinementRunner {

    private final TransactionTemplate transactions;
    private final WriteOwnershipGuard ownershipGuard;
    private final AnnouncementRefinementFailureStore failureStore;
    private final Clock clock;

    public SourceRefinementRunner(PlatformTransactionManager transactionManager,
            WriteOwnershipGuard ownershipGuard, AnnouncementRefinementFailureStore failureStore, Clock clock) {
        this.ownershipGuard = ownershipGuard;
        this.failureStore = failureStore;
        this.clock = clock;
        transactions = new TransactionTemplate(transactionManager);
        // 원천마다 따로 커밋해 한 원천의 실패가 앞서 정제한 공고를 되돌리지 않게 한다.
        transactions.setPropagationBehavior(TransactionDefinition.PROPAGATION_REQUIRES_NEW);
    }

    /**
     * 한 기관의 공고 정제 실행을 시작한다.
     *
     * @param failureKey 실패 기록에 쓰는 원천 키
     * @param announcementKey 실패 기록의 원천 키에서 그 원천을 따르는 공고의 원천 키를 만든다
     * @param committed 원천 하나의 정제가 커밋될 때마다 부른다. 커밋된 원천만 세는 기관 집계가 쓴다
     */
    public <S> AgencyRefinementRun<S> begin(AgencyCode agency, Function<S, String> failureKey,
            UnaryOperator<String> announcementKey, Runnable committed) {
        return new AgencyRefinementRun<>(
                begin(agency.name() + " 공고 정제", agency, RefinementOutcome.class, announcementKey), failureKey,
                committed);
    }

    <O extends Enum<O>> SourceRefinementRun<O> begin(String label, AgencyCode provider, Class<O> outcomeType,
            UnaryOperator<String> announcementKey) {
        return new SourceRefinementRun<>(label, provider, outcomeType, announcementKey, transactions, ownershipGuard,
                failureStore, clock);
    }
}
