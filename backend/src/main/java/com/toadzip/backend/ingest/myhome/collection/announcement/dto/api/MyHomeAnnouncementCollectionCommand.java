package com.toadzip.backend.ingest.myhome.collection.announcement.dto.api;

import com.toadzip.backend.ingest.exception.InvalidIngestRequestException;

public record MyHomeAnnouncementCollectionCommand(int pageSize, int maxPages) {

    public MyHomeAnnouncementCollectionCommand {
        if (pageSize < 1 || pageSize > 1_000 || maxPages < 1 || maxPages > 1_000) {
            throw new InvalidIngestRequestException(
                    "페이지 크기와 최대 페이지 수는 1~1000이어야 합니다."
            );
        }
    }
}
