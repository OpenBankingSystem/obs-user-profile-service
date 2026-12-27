package ua.obs.userprofile.domain.profile;
import static org.assertj.core.api.Assertions.*;
import org.junit.jupiter.api.Test;
class UaTransliteratorTest {
    @Test void transliteratesUkrainianNamesAndPreservesWordBoundaries() {
        assertThat(UaTransliterator.name("Євгенія")).isEqualTo("Yevheniia");
        assertThat(UaTransliterator.name("Юлія")).isEqualTo("Yuliia");
        assertThat(UaTransliterator.name("Згоранська-Їжакевич")).isEqualTo("Zghoranska-Yizhakevych");
        assertThat(UaTransliterator.name("Мар’яна")).isEqualTo("Mariana");
        assertThat(UaTransliterator.name("АННА МАРІЯ")).isEqualTo("Anna Mariia");
        assertThat(UaTransliterator.name("Йосип")).isEqualTo("Yosyp");
        assertThat(UaTransliterator.name("Андрі\u0301й")).isEqualTo("Andrii");
        assertThat(UaTransliterator.name("John Smith")).isEqualTo("John Smith");
        assertThat(UaTransliterator.name(null)).isEmpty();
    }
}
