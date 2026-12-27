package ua.obs.userprofile.interfaces.http.response;

/** Short client view: no internal IDs, documents, tax identifiers or file references. */
public record ProfileResponse(String firstName, String lastName, String middleName, String firstNameLatin, String lastNameLatin,
        String middleNameLatin, String email, String phoneNum, boolean photoAvailable, long version) { }
