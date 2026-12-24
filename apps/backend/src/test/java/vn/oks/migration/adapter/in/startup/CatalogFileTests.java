package vn.oks.migration.adapter.in.startup;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.assertj.core.api.Assertions.tuple;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import vn.oks.catalog.CatalogBatch.CategoryRecord;
import vn.oks.catalog.CatalogBatch.ProductRecord;

class CatalogFileTests {

    private static final String VARIANT =
            "{'sourceId':null,'name':null,'sku':null,'price':{'amount':'5','currency':'VND'},'priceVisible':true}";

    private static final String PRODUCT =
            "{'sourceId':'1','name':'Van','slug':'van','status':'PUBLISHED','brandSourceId':null,"
                    + "'primaryCategorySourceId':null,'categorySourceIds':[],'summary':null,'descriptionHtml':null,"
                    + "'specifications':[],'variants':[" + VARIANT + "],'media':[],'documents':[],"
                    + "'seoTitle':null,'seoDescription':null}";

    private static final String FILE = "{'formatVersion':1,'brands':[{'sourceId':'b','name':'B'}],"
            + "'categories':[{'sourceId':'c','name':'C','slug':'c','parentSourceId':null,'position':0}],"
            + "'products':[" + PRODUCT + "]}";

    @TempDir
    private Path folder;

    @Test
    void readsEveryKindOfRecord() throws IOException {
        CatalogFile file = read(FILE);

        assertThat(file.brands()).hasSize(1);
        assertThat(file.categories()).hasSize(1);
        assertThat(file.products()).extracting(ProductRecord::name).containsExactly("Van");
        assertThat(file.products().getFirst().variants().getFirst().price())
                .extracting("amount", "currency")
                .containsExactly("5", "VND");
    }

    @Test
    void readsTheSeoTextsOfACategory() throws IOException {
        CatalogFile file = read(FILE.replace("'position':0", "'position':0,'seoTitle':'T','seoDescription':'D'"));

        assertThat(file.categories())
                .extracting(CategoryRecord::seoTitle, CategoryRecord::seoDescription)
                .containsExactly(tuple("T", "D"));
    }

    /** The only members that may be missing: files from before they were known have the same format version. */
    @Test
    void aCategoryWithoutTheMembersForSeoTextsHasNone() throws IOException {
        assertThat(read(FILE).categories())
                .extracting(CategoryRecord::name, CategoryRecord::seoTitle, CategoryRecord::seoDescription)
                .containsExactly(tuple("C", null, null));
    }

    /** A member that is misspelt or left out would otherwise empty that field of every product, without a word. */
    @ParameterizedTest
    @CsvSource(
            delimiter = '|',
            quoteCharacter = '`',
            value = {
                "'formatVersion':1   | 'formatVersion':2    | formatVersion",
                "'formatVersion':1   | 'formatVersion':'1'  | formatVersion",
                "'formatVersion':1,  | ``                   | formatVersion",
                "'summary':null      | 'sumary':null        | summary",
                "'summary':null      | 'summary':null,'sumary':null | sumary",
                "'summary':null,     | ``                   | summary",
                "'media':[],         | ``                   | media",
                "'media':[]          | 'media':null         | products",
                "'priceVisible':true | 'priceVisible':null  | priceVisible",
                "'position':0        | 'position':'first'   | position",
                "'position':0        | 'position':0,'seoTitel':null | seoTitel",
                "'position':0        | 'position':0,'seoTitle':{} | seoTitle",
                "'slug':'c',         | ``                   | slug",
                "'categories':[      | 'categories':[null,  | categories",
                "'categories':[      | 'categories':[7,     | categories",
                "'products':[        | 'products':[null,    | products",
                "'seoTitle':null     | 'seoTitle':          | line",
            })
    void anotherFormatIsRefusedWithThePlace(String text, String replacement, String named) {
        assertThat(FILE).contains(text);

        assertThatThrownBy(() -> read(FILE.replace(text, replacement)))
                .isInstanceOf(IllegalStateException.class)
                .hasMessageContaining("catalogue.json")
                .hasMessageContaining(named);
    }

    @ParameterizedTest
    @CsvSource(
            quoteCharacter = '`',
            value = {"``", "[]", "null", "not json"})
    void whatIsNoCatalogueAtAllIsRefused(String content) {
        assertThatThrownBy(() -> read(content))
                .isInstanceOf(IllegalStateException.class)
                .hasMessageContaining("catalogue.json");
    }

    @Test
    void aFileThatIsNotThereIsRefused() {
        assertThatThrownBy(() -> CatalogFile.read(folder.resolve("missing.json")))
                .isInstanceOf(IllegalStateException.class)
                .hasMessageContaining("missing.json");
    }

    private CatalogFile read(String content) throws IOException {
        Path path = folder.resolve("catalogue.json");
        Files.writeString(path, content.replace('\'', '"'));
        return CatalogFile.read(path);
    }
}
