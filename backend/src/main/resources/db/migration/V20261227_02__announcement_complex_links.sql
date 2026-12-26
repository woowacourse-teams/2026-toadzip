-- 공고 단지 하나가 제품 단지 여러 곳을 가리킬 수 있게 연결을 표로 옮긴다. 매입임대 공고의 주택군 하나('북구1')는 건물 여러 곳의 집을 함께 모집한다.
--
-- 지금부터 연결의 원본은 announcement_complex_links다. announcement_complexes.housing_complex_id는 이전 버전이 읽는 값으로 남기고,
-- 새 버전은 한 곳만 이은 공고 단지에만 같은 값을 적는다(여러 곳이면 비운다). 이 열은 다음 배포에서 지운다.
-- 되돌리기: 이전 버전으로 돌아가도 한 곳만 이은 공고 단지는 그대로 보인다. 여러 곳을 이은 공고 단지는 미연결로 보이고 연결 표에는 남는다.
-- 두 버전이 함께 떠 있는 동안 이전 버전에서 바꾼 연결은 이 표에 없다. 이전 버전을 멈춘 뒤 다시 맞추는 SQL은 docs/operations/deployment.md에 있다.
CREATE TABLE announcement_complex_links (
    announcement_complex_id BIGINT NOT NULL REFERENCES announcement_complexes (id) ON DELETE CASCADE,
    housing_complex_id BIGINT NOT NULL REFERENCES housing_complexes (id),
    CONSTRAINT pk_announcement_complex_links PRIMARY KEY (announcement_complex_id, housing_complex_id)
);

CREATE INDEX idx_announcement_complex_links_complex ON announcement_complex_links (housing_complex_id);

INSERT INTO announcement_complex_links (announcement_complex_id, housing_complex_id)
SELECT id, housing_complex_id
FROM announcement_complexes
WHERE housing_complex_id IS NOT NULL;
