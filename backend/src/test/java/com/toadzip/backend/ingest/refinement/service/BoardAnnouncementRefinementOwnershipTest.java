package com.toadzip.backend.ingest.refinement.service;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.Mockito.doThrow;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;

import com.toadzip.backend.housing.domain.AgencyCode;
import com.toadzip.backend.ingest.pipeline.service.IngestExecutionExtension;
import com.toadzip.backend.ingest.refinement.domain.AgencyAnnouncementTranslation;
import com.toadzip.backend.ingest.refinement.domain.RevisionRule;
import com.toadzip.backend.ingest.refinement.repository.AnnouncementRefinementFailureStore;
import com.toadzip.backend.ingest.sh.translation.ShAnnouncementTranslator;
import com.toadzip.backend.writeownership.exception.WriteOwnershipLostException;
import com.toadzip.backend.writeownership.service.WriteOwnershipGuard;
import java.time.Clock;
import java.util.ArrayList;
import java.util.List;
import java.util.Optional;
import java.util.function.Function;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.springframework.transaction.PlatformTransactionManager;

@ExtendWith(IngestExecutionExtension.class)
class BoardAnnouncementRefinementOwnershipTest {

    @Test
    void 실행_소유권을_잃으면_남은_원천을_시도하지_않고_예외를_전파한다() {
        var guard = mock(WriteOwnershipGuard.class);
        doThrow(new WriteOwnershipLostException()).when(guard).verifyWrite();
        var refined = new ArrayList<String>();
        var translator = new AgencyAnnouncementTranslator<String>() {
            @Override
            public AgencyCode agency() {
                return AgencyCode.SH;
            }

            @Override
            public RevisionRule revisionRule() {
                return ShAnnouncementTranslator.REVISION_RULE;
            }

            @Override
            public Optional<AgencyAnnouncementTranslation> translate(String target) {
                refined.add(target);
                return Optional.empty();
            }
        };
        var source = BoardRefinementSource.of(translator, Function.identity(), keys -> keys);
        var service = new BoardAnnouncementRefinementService(
                new SourceRefinementRunner(mock(PlatformTransactionManager.class), guard,
                        mock(AnnouncementRefinementFailureStore.class), Clock.systemUTC()),
                mock(AgencyAnnouncementRefiner.class), mock(RevisionLinker.class));

        assertThatThrownBy(() -> service.begin(source).refinePage(List.of("1", "2", "3")))
                .isInstanceOf(WriteOwnershipLostException.class);

        verify(guard, times(1)).verifyWrite();
        assertThat(refined).isEmpty();
    }
}
