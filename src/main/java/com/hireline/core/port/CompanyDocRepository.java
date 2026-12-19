package com.hireline.core.port;

import java.util.List;

import com.hireline.core.company.CompanyDoc;

public interface CompanyDocRepository {

    /** The newest version of each kind, in kind order. */
    List<CompanyDoc> current();

    /** Adds the next version of this kind. */
    CompanyDoc add(CompanyDoc.Kind kind, String title, String body);

    boolean isEmpty();
}
