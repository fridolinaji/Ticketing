package id.mdd.mifare_mdd_lib.model;

import com.google.gson.annotations.SerializedName;
import java.util.ArrayList;
import kotlin.Metadata;
import kotlin.jvm.internal.DefaultConstructorMarker;
import kotlin.jvm.internal.Intrinsics;

@Metadata(d1 = {"\u0000:\n\u0002\u0018\u0002\n\u0002\u0010\u0000\n\u0000\n\u0002\u0018\u0002\n\u0000\n\u0002\u0018\u0002\n\u0000\n\u0002\u0018\u0002\n\u0002\u0018\u0002\n\u0002\u0018\u0002\n\u0002\b\u0012\n\u0002\u0010\u000b\n\u0002\b\u0002\n\u0002\u0010\b\n\u0000\n\u0002\u0010\u000e\n\u0000\b\u0086\b\u0018\u00002\u00020\u0001B7\u0012\n\b\u0002\u0010\u0002\u001a\u0004\u0018\u00010\u0003\u0012\n\b\u0002\u0010\u0004\u001a\u0004\u0018\u00010\u0005\u0012\u0018\b\u0002\u0010\u0006\u001a\u0012\u0012\u0004\u0012\u00020\b0\u0007j\b\u0012\u0004\u0012\u00020\b`\t¢\u0006\u0002\u0010\nJ\u000b\u0010\u0017\u001a\u0004\u0018\u00010\u0003HÆ\u0003J\u000b\u0010\u0018\u001a\u0004\u0018\u00010\u0005HÆ\u0003J\u0019\u0010\u0019\u001a\u0012\u0012\u0004\u0012\u00020\b0\u0007j\b\u0012\u0004\u0012\u00020\b`\tHÆ\u0003J;\u0010\u001a\u001a\u00020\u00002\n\b\u0002\u0010\u0002\u001a\u0004\u0018\u00010\u00032\n\b\u0002\u0010\u0004\u001a\u0004\u0018\u00010\u00052\u0018\b\u0002\u0010\u0006\u001a\u0012\u0012\u0004\u0012\u00020\b0\u0007j\b\u0012\u0004\u0012\u00020\b`\tHÆ\u0001J\u0013\u0010\u001b\u001a\u00020\u001c2\b\u0010\u001d\u001a\u0004\u0018\u00010\u0001HÖ\u0003J\t\u0010\u001e\u001a\u00020\u001fHÖ\u0001J\t\u0010 \u001a\u00020!HÖ\u0001R \u0010\u0004\u001a\u0004\u0018\u00010\u00058\u0006@\u0006X\u0087\u000e¢\u0006\u000e\n\u0000\u001a\u0004\b\u000b\u0010\f\"\u0004\b\r\u0010\u000eR.\u0010\u0006\u001a\u0012\u0012\u0004\u0012\u00020\b0\u0007j\b\u0012\u0004\u0012\u00020\b`\t8\u0006@\u0006X\u0087\u000e¢\u0006\u000e\n\u0000\u001a\u0004\b\u000f\u0010\u0010\"\u0004\b\u0011\u0010\u0012R \u0010\u0002\u001a\u0004\u0018\u00010\u00038\u0006@\u0006X\u0087\u000e¢\u0006\u000e\n\u0000\u001a\u0004\b\u0013\u0010\u0014\"\u0004\b\u0015\u0010\u0016¨\u0006\""}, d2 = {"Lid/mdd/mifare_mdd_lib/model/TopupConfirmResponse;", "", "response", "Lid/mdd/mifare_mdd_lib/model/ResponseTopupConfirm;", "data", "Lid/mdd/mifare_mdd_lib/model/DataTopupConfirm;", "errors", "Ljava/util/ArrayList;", "Lid/mdd/mifare_mdd_lib/model/ErrorsTopupConfirm;", "Lkotlin/collections/ArrayList;", "(Lid/mdd/mifare_mdd_lib/model/ResponseTopupConfirm;Lid/mdd/mifare_mdd_lib/model/DataTopupConfirm;Ljava/util/ArrayList;)V", "getData", "()Lid/mdd/mifare_mdd_lib/model/DataTopupConfirm;", "setData", "(Lid/mdd/mifare_mdd_lib/model/DataTopupConfirm;)V", "getErrors", "()Ljava/util/ArrayList;", "setErrors", "(Ljava/util/ArrayList;)V", "getResponse", "()Lid/mdd/mifare_mdd_lib/model/ResponseTopupConfirm;", "setResponse", "(Lid/mdd/mifare_mdd_lib/model/ResponseTopupConfirm;)V", "component1", "component2", "component3", "copy", "equals", "", "other", "hashCode", "", "toString", "", "mifare_mdd_lib_release"}, k = 1, mv = {1, 6, 0}, xi = 48)
public final class TopupConfirmResponse {

    @SerializedName("data")
    private DataTopupConfirm data;

    @SerializedName("errors")
    private ArrayList<ErrorsTopupConfirm> errors;

    @SerializedName("response")
    private ResponseTopupConfirm response;

    public TopupConfirmResponse() {
        this(null, null, null, 7, null);
    }

    public static TopupConfirmResponse copy$default(TopupConfirmResponse topupConfirmResponse, ResponseTopupConfirm responseTopupConfirm, DataTopupConfirm dataTopupConfirm, ArrayList arrayList, int i, Object obj) {
        if ((i & 1) != 0) {
            responseTopupConfirm = topupConfirmResponse.response;
        }
        if ((i & 2) != 0) {
            dataTopupConfirm = topupConfirmResponse.data;
        }
        if ((i & 4) != 0) {
            arrayList = topupConfirmResponse.errors;
        }
        return topupConfirmResponse.copy(responseTopupConfirm, dataTopupConfirm, arrayList);
    }

    public final ResponseTopupConfirm getResponse() {
        return this.response;
    }

    public final DataTopupConfirm getData() {
        return this.data;
    }

    public final ArrayList<ErrorsTopupConfirm> component3() {
        return this.errors;
    }

    public final TopupConfirmResponse copy(ResponseTopupConfirm response, DataTopupConfirm data, ArrayList<ErrorsTopupConfirm> errors) {
        Intrinsics.checkNotNullParameter(errors, "errors");
        return new TopupConfirmResponse(response, data, errors);
    }

    public boolean equals(Object other) {
        if (this == other) {
            return true;
        }
        if (!(other instanceof TopupConfirmResponse)) {
            return false;
        }
        TopupConfirmResponse topupConfirmResponse = (TopupConfirmResponse) other;
        return Intrinsics.areEqual(this.response, topupConfirmResponse.response) && Intrinsics.areEqual(this.data, topupConfirmResponse.data) && Intrinsics.areEqual(this.errors, topupConfirmResponse.errors);
    }

    public int hashCode() {
        ResponseTopupConfirm responseTopupConfirm = this.response;
        int iHashCode = (responseTopupConfirm == null ? 0 : responseTopupConfirm.hashCode()) * 31;
        DataTopupConfirm dataTopupConfirm = this.data;
        return ((iHashCode + (dataTopupConfirm != null ? dataTopupConfirm.hashCode() : 0)) * 31) + this.errors.hashCode();
    }

    public String toString() {
        return "TopupConfirmResponse(response=" + this.response + ", data=" + this.data + ", errors=" + this.errors + ')';
    }

    public TopupConfirmResponse(ResponseTopupConfirm responseTopupConfirm, DataTopupConfirm dataTopupConfirm, ArrayList<ErrorsTopupConfirm> arrayList) {
        Intrinsics.checkNotNullParameter(arrayList, "errors");
        this.response = responseTopupConfirm;
        this.data = dataTopupConfirm;
        this.errors = arrayList;
    }

    public TopupConfirmResponse(ResponseTopupConfirm responseTopupConfirm, DataTopupConfirm dataTopupConfirm, ArrayList arrayList, int i, DefaultConstructorMarker defaultConstructorMarker) {
        this((i & 1) != 0 ? new ResponseTopupConfirm(null, null, null, null, 15, null) : responseTopupConfirm, (i & 2) != 0 ? new DataTopupConfirm(null, null, null, null, null, null, 63, null) : dataTopupConfirm, (i & 4) != 0 ? new ArrayList() : arrayList);
    }

    public final ResponseTopupConfirm getResponse() {
        return this.response;
    }

    public final void setResponse(ResponseTopupConfirm responseTopupConfirm) {
        this.response = responseTopupConfirm;
    }

    public final DataTopupConfirm getData() {
        return this.data;
    }

    public final void setData(DataTopupConfirm dataTopupConfirm) {
        this.data = dataTopupConfirm;
    }

    public final ArrayList<ErrorsTopupConfirm> getErrors() {
        return this.errors;
    }

    public final void setErrors(ArrayList<ErrorsTopupConfirm> arrayList) {
        Intrinsics.checkNotNullParameter(arrayList, "<set-?>");
        this.errors = arrayList;
    }
}
