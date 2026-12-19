package com.myapp.myapplication.core.session;

import org.junit.Test;
import static org.junit.Assert.*;

public class AccountScopeTest {
    private String db(String server, String url, String user) {
        return AccountScope.databaseNameFor(AccountScope.identity(server, url, user));
    }
    @Test public void separateServersAndUsers() {
        assertNotEquals(db("one","a","1"), db("two","a","1"));
        assertNotEquals(db("one","a","1"), db("one","a","2"));
        assertEquals(db("one","a","1"), db("one","b","1"));
        assertNotEquals(db(null,"a","1"), db(null,"b","1"));
        assertNotEquals(AccountScope.databaseNameFor("1"), db(null,"a","1"));
    }
}
