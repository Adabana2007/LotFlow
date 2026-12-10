package com.lotflow.ai.search;

import com.lotflow.common.CursorPageVO;
import com.lotflow.entity.ListingDO;
import com.lotflow.mapper.ListingMapper;
import com.lotflow.vo.ListingVO;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;

import java.util.List;

/**
 * 商品关键词与游标分页检索服务（基于 PostgreSQL 公开在售商品索引查询）。
 *
 * @author LotFlow
 * @date 2026/12/09
 */
@Service
@RequiredArgsConstructor
public class SearchService {

    private static final int MAX_PAGE_SIZE = 50;

    private final ListingMapper listingMapper;

    public CursorPageVO<ListingVO> search(String query, String cursor, int requestedLimit) {
        int limit = Math.max(1, Math.min(requestedLimit, MAX_PAGE_SIZE));
        List<ListingDO> rows = listingMapper.searchVisiblePage(query, parseCursor(cursor), limit);
        String next = rows.isEmpty() ? null : rows.getLast().getId().toString();
        return new CursorPageVO<>(rows.stream().map(ListingVO::from).toList(), next);
    }

    private Long parseCursor(String cursor) {
        if (cursor == null || cursor.isBlank()) {
            return null;
        }
        return Long.parseLong(cursor);
    }
}
