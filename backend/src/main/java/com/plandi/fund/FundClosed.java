package com.plandi.fund;

import java.util.List;

/** Phát đồng bộ trong transaction rời quỹ Cặp đôi; {@code formerMemberIds} là các thành viên lúc quỹ đóng. */
public record FundClosed(long fundId, List<Long> formerMemberIds) {}
