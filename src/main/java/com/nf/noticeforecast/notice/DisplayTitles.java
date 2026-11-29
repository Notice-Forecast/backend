package com.nf.noticeforecast.notice;

import java.util.Arrays;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * 화면·푸시에 보낼 제목을 정리한다(CLAUDE.md 16.5, 11/29 결정). DB의 원래 제목은 바꾸지 않는다.
 * <ul>
 *   <li>제목 맨 앞 대괄호가 게시 부서와 같으면(공백·가운뎃점 무시) 그 대괄호 하나를 지운다. 부서와 다르면 그대로 둔다.</li>
 *   <li>제목 끝에 한글 없이 한자가 든 덩어리(중국어 번역)가 붙어 있으면 지운다. 지우고 한글이 남지 않으면 지우지 않는다.</li>
 * </ul>
 */
public final class DisplayTitles {

    private static final Pattern LEADING_TAG = Pattern.compile("^\\s*\\[([^\\]]*)]\\s*");
    private static final Pattern HANGUL = Pattern.compile("[가-힣]");
    private static final Pattern HAN = Pattern.compile("\\p{IsHan}");

    private DisplayTitles() {
    }

    public static String clean(String title, String department) {
        if (title == null) {
            return null;
        }
        return stripTrailingChinese(stripDepartmentTag(title, department));
    }

    static String stripDepartmentTag(String title, String department) {
        if (department == null || department.isBlank()) {
            return title;
        }
        Matcher matcher = LEADING_TAG.matcher(title);
        if (!matcher.find() || !DepartmentNames.normalize(matcher.group(1)).equals(DepartmentNames.normalize(department))) {
            return title;
        }
        String rest = title.substring(matcher.end());
        return rest.isBlank() ? title : rest;
    }

    /**
     * 공백으로 나눈 끝 덩어리 중 한글이 없는 것들을 보고, 그중 한자가 두 글자 이상 든 첫 덩어리부터 끝까지 지운다.
     * "(~12/5) 2027学年…"처럼 번역 앞의 한글 없는 덩어리(마감 표기 등)는 남긴다.
     */
    static String stripTrailingChinese(String title) {
        String[] tokens = title.strip().split("\\s+");
        int tailStart = tokens.length;
        while (tailStart > 0 && !HANGUL.matcher(tokens[tailStart - 1]).find()) {
            tailStart--;
        }
        if (tailStart == 0) {
            return title;
        }
        for (int i = tailStart; i < tokens.length; i++) {
            if (HAN.matcher(tokens[i]).results().count() >= 2) {
                return String.join(" ", Arrays.copyOfRange(tokens, 0, i));
            }
        }
        return title;
    }
}
