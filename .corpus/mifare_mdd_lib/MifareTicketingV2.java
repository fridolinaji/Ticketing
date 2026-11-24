package id.mdd.mifare_mdd_lib;

import com.medicom.dudikov.mybanklibrary.mddMoneyLib;
import com.medicom.dudikov.mybanklibrary.readerLib;
import com.medicom.organicdrv.OrganicDriver;
import com.medicom.organicdrv.utilsLib;
import com.sunmi.scan.Config;
import id.mdd.mifare_mdd_lib.model.Gate;
import id.mdd.mifare_mdd_lib.model.Ticket;
import id.mdd.mifare_mdd_lib.model.TicketingCode;
import id.mdd.mifare_mdd_lib.model.TicketingResult;
import id.mdd.mifare_mdd_lib.model.historycard.DataCard;
import id.mdd.mifare_mdd_lib.services.ApiUtils;
import java.util.ArrayList;
import java.util.Date;
import java.util.Iterator;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import kotlin.Metadata;
import kotlin.ResultKt;
import kotlin.UInt;
import kotlin.Unit;
import kotlin.collections.CollectionsKt;
import kotlin.coroutines.Continuation;
import kotlin.coroutines.intrinsics.IntrinsicsKt;
import kotlin.coroutines.jvm.internal.Boxing;
import kotlin.coroutines.jvm.internal.ContinuationImpl;
import kotlin.coroutines.jvm.internal.DebugMetadata;
import kotlin.coroutines.jvm.internal.SuspendLambda;
import kotlin.io.ConstantsKt;
import kotlin.jvm.functions.Function2;
import kotlin.jvm.internal.Intrinsics;
import kotlin.text.CharsKt;
import kotlin.text.StringsKt;
import kotlinx.coroutines.BuildersKt__BuildersKt;
import kotlinx.coroutines.BuildersKt__Builders_commonKt;
import kotlinx.coroutines.CoroutineScope;
import kotlinx.coroutines.DelayKt;
import kotlinx.coroutines.Job;
import kotlinx.coroutines.scheduling.WorkQueueKt;
import okio.ByteString;
import org.apache.http.cookie.ClientCookie;

@Metadata(d1 = {"\u0000f\n\u0002\u0018\u0002\n\u0002\u0010\u0000\n\u0000\n\u0002\u0018\u0002\n\u0002\b\u0002\n\u0002\u0010\u000b\n\u0002\b\u0005\n\u0002\u0010\b\n\u0002\b\u0004\n\u0002\u0018\u0002\n\u0002\b\n\n\u0002\u0018\u0002\n\u0002\b\b\n\u0002\u0018\u0002\n\u0002\b\u0005\n\u0002\u0018\u0002\n\u0002\b\t\n\u0002\u0010\u000e\n\u0002\b\u0007\n\u0002\u0010\u0002\n\u0002\b\t\n\u0002\u0010\u0015\n\u0002\b\u0010\n\u0002\u0010 \n\u0002\u0018\u0002\n\u0002\b\u0017\u0018\u00002\u00020\u0001B\r\u0012\u0006\u0010\u0002\u001a\u00020\u0003¢\u0006\u0002\u0010\u0004JB\u00103\u001a\u00020\u00062\u0006\u00104\u001a\u0002052\u0006\u00106\u001a\u00020\u00062\u0006\u00107\u001a\u00020\u00062\u0006\u00108\u001a\u00020\u00062\u0006\u00109\u001a\u00020\u00062\b\b\u0002\u0010:\u001a\u00020\u00062\u0006\u0010;\u001a\u00020%H\u0002J\u000e\u0010<\u001a\u00020=2\u0006\u0010>\u001a\u00020\fJ\u0010\u0010?\u001a\u00020%2\u0006\u0010>\u001a\u00020\fH\u0002J \u0010@\u001a\u00020\u00062\u0006\u00104\u001a\u0002052\u0006\u0010A\u001a\u00020\f2\u0006\u0010;\u001a\u00020%H\u0002J\u0010\u0010B\u001a\u00020%2\u0006\u00106\u001a\u00020\u0006H\u0002J\u0016\u0010C\u001a\u00020=2\u0006\u0010D\u001a\u00020\u00062\u0006\u00106\u001a\u00020\u0006J \u0010E\u001a\u00020\u00062\u0006\u00104\u001a\u0002052\u0006\u0010F\u001a\u00020G2\u0006\u0010;\u001a\u00020%H\u0002J \u0010H\u001a\u00020\u00062\u0006\u00104\u001a\u0002052\u0006\u0010F\u001a\u00020G2\u0006\u0010;\u001a\u00020%H\u0002J \u0010I\u001a\u00020\u00062\u0006\u00104\u001a\u0002052\u0006\u0010F\u001a\u00020G2\u0006\u0010;\u001a\u00020%H\u0002J \u0010J\u001a\u00020\u00062\u0006\u00104\u001a\u0002052\u0006\u0010F\u001a\u00020G2\u0006\u0010;\u001a\u00020%H\u0002J6\u0010K\u001a\u00020=2\u0006\u0010L\u001a\u0002052\u0006\u0010M\u001a\u0002052\u0006\u0010N\u001a\u00020\f2\u0006\u0010O\u001a\u00020\f2\u0006\u0010P\u001a\u00020\f2\u0006\u0010Q\u001a\u00020\fJ8\u0010R\u001a\u00020%2\u0006\u0010L\u001a\u0002052\u0006\u0010M\u001a\u0002052\u0006\u0010N\u001a\u00020\f2\u0006\u0010O\u001a\u00020\f2\u0006\u0010P\u001a\u00020\f2\u0006\u0010Q\u001a\u00020\fH\u0002J\u0018\u0010S\u001a\u00020=2\u0006\u00104\u001a\u0002052\u0006\u0010F\u001a\u00020GH\u0002J\u0006\u0010T\u001a\u00020=J\b\u0010U\u001a\u00020%H\u0002J\u0014\u0010V\u001a\u00020=2\f\u0010W\u001a\b\u0012\u0004\u0012\u00020Y0XJ\u0016\u0010Z\u001a\u00020%2\f\u0010W\u001a\b\u0012\u0004\u0012\u00020Y0XH\u0002J\u0016\u0010[\u001a\u00020=2\u0006\u0010\\\u001a\u00020\f2\u0006\u0010]\u001a\u00020\fJ\u0018\u0010^\u001a\u00020%2\u0006\u0010\\\u001a\u00020\f2\u0006\u0010]\u001a\u00020\fH\u0002J\u000e\u0010_\u001a\u00020=2\u0006\u0010`\u001a\u00020\u0006J\u0010\u0010a\u001a\u00020%2\u0006\u0010`\u001a\u00020\u0006H\u0002J\u000e\u0010b\u001a\u00020=2\u0006\u0010>\u001a\u00020\fJ\u0010\u0010c\u001a\u00020%2\u0006\u0010>\u001a\u00020\fH\u0002J \u0010d\u001a\u00020\u00062\u0006\u00104\u001a\u0002052\u0006\u0010e\u001a\u00020\f2\u0006\u0010F\u001a\u00020GH\u0002J\u0016\u0010f\u001a\u00020=2\u0006\u0010g\u001a\u0002052\u0006\u0010>\u001a\u00020\fJ\u0018\u0010h\u001a\u00020%2\u0006\u0010g\u001a\u0002052\u0006\u0010>\u001a\u00020\fH\u0002J.\u0010i\u001a\u00020=2\f\u0010j\u001a\b\u0012\u0004\u0012\u00020Y0X2\u0006\u0010k\u001a\u0002052\u0006\u0010l\u001a\u00020\u00062\b\b\u0002\u0010m\u001a\u00020\u0006J9\u0010n\u001a\u00020%2\f\u0010j\u001a\b\u0012\u0004\u0012\u00020Y0X2\u0006\u0010k\u001a\u0002052\u0006\u0010l\u001a\u00020\u00062\b\b\u0002\u0010m\u001a\u00020\u0006H\u0082@ø\u0001\u0000¢\u0006\u0002\u0010oR\u001a\u0010\u0005\u001a\u00020\u0006X\u0086\u000e¢\u0006\u000e\n\u0000\u001a\u0004\b\u0007\u0010\b\"\u0004\b\t\u0010\nR\u000e\u0010\u000b\u001a\u00020\fX\u0082\u000e¢\u0006\u0002\n\u0000R\u001a\u0010\r\u001a\u00020\u0006X\u0086\u000e¢\u0006\u000e\n\u0000\u001a\u0004\b\u000e\u0010\b\"\u0004\b\u000f\u0010\nR\u000e\u0010\u0010\u001a\u00020\u0011X\u0082\u000e¢\u0006\u0002\n\u0000R\u000e\u0010\u0012\u001a\u00020\fX\u0082\u000e¢\u0006\u0002\n\u0000R\u001a\u0010\u0013\u001a\u00020\fX\u0086\u000e¢\u0006\u000e\n\u0000\u001a\u0004\b\u0014\u0010\u0015\"\u0004\b\u0016\u0010\u0017R\u000e\u0010\u0018\u001a\u00020\u0011X\u0082\u000e¢\u0006\u0002\n\u0000R\u000e\u0010\u0019\u001a\u00020\fX\u0082\u000e¢\u0006\u0002\n\u0000R\u000e\u0010\u001a\u001a\u00020\fX\u0082\u000e¢\u0006\u0002\n\u0000R\u001a\u0010\u001b\u001a\u00020\u001cX\u0086\u000e¢\u0006\u000e\n\u0000\u001a\u0004\b\u001d\u0010\u001e\"\u0004\b\u001f\u0010 R\u001a\u0010!\u001a\u00020\u001cX\u0086\u000e¢\u0006\u000e\n\u0000\u001a\u0004\b\"\u0010\u001e\"\u0004\b#\u0010 R\u001a\u0010$\u001a\u00020%X\u0086\u000e¢\u0006\u000e\n\u0000\u001a\u0004\b&\u0010'\"\u0004\b(\u0010)R\u000e\u0010\u0002\u001a\u00020\u0003X\u0082\u0004¢\u0006\u0002\n\u0000R\u000e\u0010*\u001a\u00020+X\u0082\u000e¢\u0006\u0002\n\u0000R\u000e\u0010,\u001a\u00020\u0011X\u0082\u000e¢\u0006\u0002\n\u0000R\u000e\u0010-\u001a\u00020\u0011X\u0082\u000e¢\u0006\u0002\n\u0000R\u000e\u0010.\u001a\u00020\u0011X\u0082\u000e¢\u0006\u0002\n\u0000R\u000e\u0010/\u001a\u00020\u0011X\u0082\u000e¢\u0006\u0002\n\u0000R\u000e\u00100\u001a\u00020\u0011X\u0082\u000e¢\u0006\u0002\n\u0000R\u000e\u00101\u001a\u00020\u0011X\u0082\u000e¢\u0006\u0002\n\u0000R\u000e\u00102\u001a\u00020\u0011X\u0082\u000e¢\u0006\u0002\n\u0000\u0082\u0002\u0004\n\u0002\b\u0019¨\u0006p"}, d2 = {"Lid/mdd/mifare_mdd_lib/MifareTicketingV2;", "", "lib", "Lid/mdd/mifare_mdd_lib/MifareTicketing;", "(Lid/mdd/mifare_mdd_lib/MifareTicketing;)V", "acceptConfirmation", "", "getAcceptConfirmation", "()Z", "setAcceptConfirmation", "(Z)V", "cSessionId", "", "cancelConfirmation", "getCancelConfirmation", "setCancelConfirmation", "deductBalanceCardJob", "Lkotlinx/coroutines/Job;", "fCardType", "fTimeOut", "getFTimeOut", "()I", "setFTimeOut", "(I)V", "getCardInfoJob", "hostCardExpirity", "hostCardExtendExpirity", "lastCard", "Lid/mdd/mifare_mdd_lib/model/Ticket;", "getLastCard", "()Lid/mdd/mifare_mdd_lib/model/Ticket;", "setLastCard", "(Lid/mdd/mifare_mdd_lib/model/Ticket;)V", "lastCardBeforePerso", "getLastCardBeforePerso", "setLastCardBeforePerso", "lastResult", "Lid/mdd/mifare_mdd_lib/model/TicketingResult;", "getLastResult", "()Lid/mdd/mifare_mdd_lib/model/TicketingResult;", "setLastResult", "(Lid/mdd/mifare_mdd_lib/model/TicketingResult;)V", "mExecutors", "Ljava/util/concurrent/ExecutorService;", "postPersoCardPOSJob", "readMifareCardAllBlockJob", "redeemTicketJob", "refundCardJob", "refundDepositBalanceCardJob", "topupBalanceCardJob", "topupTicketJob", "checkHostValidation", "libFn", "", "isCheckValidation", "isCheckMinExpiry", "isCheckListHistory", "isGetExpCardFromHostValidation", "isGetExtendedExpCardFromHostValidation", "result", "deductBalanceCard", "", "amount", "deductBalanceCardTask", "findCard", "timeout", "getAllInfoTicket", "getCardInfo", "isSync", "getCardInfoNative", "errorCode", "", "getCardType", "getRegDB", "getTicketListAndQty", "postPersoCardPOS", "name", "regDb", "expirity", ClientCookie.VERSION_ATTR, "deposit", "minBalance", "postPersoCardPOSTask", "raiseAppTrxCounter", "readMifareCardAllBlock", "readMifareCardAllBlockTask", "redeemMultiTicket", "listTicket", "", "Lid/mdd/mifare_mdd_lib/model/Gate;", "redeemMultiTicketTask", "redeemTicket", "gate", "quantity", "redeemTicketTask", "refundCard", "cashOutOnly", "refundCardTask", "refundDepositBalanceCard", "refundDepositBalanceCardTask", "setCardType", "cardType", "topupBalanceCard", "cardNumberInquiry", "topupBalanceCardTask", "topupTicket", "listGate", "uid", "isPosPerso", "isMulti", "topupTicketTask", "(Ljava/util/List;Ljava/lang/String;ZZLkotlin/coroutines/Continuation;)Ljava/lang/Object;", "mifare_mdd_lib_release"}, k = 1, mv = {1, 6, 0}, xi = 48)
public final class MifareTicketingV2 {
    private boolean acceptConfirmation;
    private int cSessionId;
    private boolean cancelConfirmation;
    private Job deductBalanceCardJob;
    private int fCardType;
    private int fTimeOut;
    private Job getCardInfoJob;
    private int hostCardExpirity;
    private int hostCardExtendExpirity;
    private Ticket lastCard;
    private Ticket lastCardBeforePerso;
    private TicketingResult lastResult;
    private final MifareTicketing lib;
    private ExecutorService mExecutors;
    private Job postPersoCardPOSJob;
    private Job readMifareCardAllBlockJob;
    private Job redeemTicketJob;
    private Job refundCardJob;
    private Job refundDepositBalanceCardJob;
    private Job topupBalanceCardJob;
    private Job topupTicketJob;

    @Metadata(k = 3, mv = {1, 6, 0}, xi = 48)
    @DebugMetadata(c = "id.mdd.mifare_mdd_lib.MifareTicketingV2", f = "MifareTicketingV2.kt", i = {0, 0, 0, 0, 0, 0}, l = {727}, m = "topupTicketTask", n = {"this", "listGate", "libFn", "result", "errorCode", "isMulti"}, s = {"L$0", "L$1", "L$2", "L$3", "L$4", "Z$0"})
    static final class C00671 extends ContinuationImpl {
        Object L$0;
        Object L$1;
        Object L$2;
        Object L$3;
        Object L$4;
        boolean Z$0;
        int label;
        Object result;

        C00671(Continuation<? super C00671> continuation) {
            super(continuation);
        }

        @Override
        public final Object invokeSuspend(Object obj) {
            this.result = obj;
            this.label |= Integer.MIN_VALUE;
            return MifareTicketingV2.this.topupTicketTask(null, null, false, false, this);
        }
    }

    public MifareTicketingV2(MifareTicketing mifareTicketing) throws InterruptedException {
        Intrinsics.checkNotNullParameter(mifareTicketing, "lib");
        this.lib = mifareTicketing;
        ExecutorService executorServiceNewFixedThreadPool = Executors.newFixedThreadPool(2);
        Intrinsics.checkNotNullExpressionValue(executorServiceNewFixedThreadPool, "newFixedThreadPool(2)");
        this.mExecutors = executorServiceNewFixedThreadPool;
        BuildersKt__BuildersKt.runBlocking$default(null, new AnonymousClass1(null), 1, null);
        this.fCardType = OrganicDriver.CARDTYPE_MIFARE;
        this.fTimeOut = 5000;
        this.lastResult = new TicketingResult(null, 0, null, null, 15, null);
        this.lastCard = Ticket.INSTANCE.getEmptyTicket();
        this.lastCardBeforePerso = Ticket.INSTANCE.getEmptyTicket();
    }

    @Metadata(d1 = {"\u0000\n\n\u0000\n\u0002\u0010\u0002\n\u0002\u0018\u0002\u0010\u0000\u001a\u00020\u0001*\u00020\u0002H\u008a@"}, d2 = {"<anonymous>", "", "Lkotlinx/coroutines/CoroutineScope;"}, k = 3, mv = {1, 6, 0}, xi = 48)
    @DebugMetadata(c = "id.mdd.mifare_mdd_lib.MifareTicketingV2$1", f = "MifareTicketingV2.kt", i = {}, l = {}, m = "invokeSuspend", n = {}, s = {})
    static final class AnonymousClass1 extends SuspendLambda implements Function2<CoroutineScope, Continuation<? super Unit>, Object> {
        private Object L$0;
        int label;

        AnonymousClass1(Continuation<? super AnonymousClass1> continuation) {
            super(2, continuation);
        }

        @Override
        public final Continuation<Unit> create(Object obj, Continuation<?> continuation) {
            AnonymousClass1 anonymousClass1 = MifareTicketingV2.this.new AnonymousClass1(continuation);
            anonymousClass1.L$0 = obj;
            return anonymousClass1;
        }

        @Override
        public final Object invoke(CoroutineScope coroutineScope, Continuation<? super Unit> continuation) {
            return ((AnonymousClass1) create(coroutineScope, continuation)).invokeSuspend(Unit.INSTANCE);
        }

        @Metadata(d1 = {"\u0000\n\n\u0000\n\u0002\u0010\u0002\n\u0002\u0018\u0002\u0010\u0000\u001a\u00020\u0001*\u00020\u0002H\u008a@"}, d2 = {"<anonymous>", "", "Lkotlinx/coroutines/CoroutineScope;"}, k = 3, mv = {1, 6, 0}, xi = 48)
        @DebugMetadata(c = "id.mdd.mifare_mdd_lib.MifareTicketingV2$1$1", f = "MifareTicketingV2.kt", i = {}, l = {}, m = "invokeSuspend", n = {}, s = {})
        static final class C00371 extends SuspendLambda implements Function2<CoroutineScope, Continuation<? super Unit>, Object> {
            int label;

            C00371(Continuation<? super C00371> continuation) {
                super(2, continuation);
            }

            @Override
            public final Continuation<Unit> create(Object obj, Continuation<?> continuation) {
                return new C00371(continuation);
            }

            @Override
            public final Object invoke(CoroutineScope coroutineScope, Continuation<? super Unit> continuation) {
                return ((C00371) create(coroutineScope, continuation)).invokeSuspend(Unit.INSTANCE);
            }

            @Override
            public final Object invokeSuspend(Object obj) throws Throwable {
                IntrinsicsKt.getCOROUTINE_SUSPENDED();
                if (this.label != 0) {
                    throw new IllegalStateException("call to 'resume' before 'invoke' with coroutine");
                }
                ResultKt.throwOnFailure(obj);
                return Unit.INSTANCE;
            }
        }

        @Override
        public final Object invokeSuspend(Object obj) throws Throwable {
            IntrinsicsKt.getCOROUTINE_SUSPENDED();
            if (this.label != 0) {
                throw new IllegalStateException("call to 'resume' before 'invoke' with coroutine");
            }
            ResultKt.throwOnFailure(obj);
            CoroutineScope coroutineScope = (CoroutineScope) this.L$0;
            MifareTicketingV2.this.getCardInfoJob = BuildersKt__Builders_commonKt.launch$default(coroutineScope, null, null, new C00371(null), 3, null);
            MifareTicketingV2.this.postPersoCardPOSJob = BuildersKt__Builders_commonKt.launch$default(coroutineScope, null, null, new AnonymousClass2(null), 3, null);
            MifareTicketingV2.this.topupTicketJob = BuildersKt__Builders_commonKt.launch$default(coroutineScope, null, null, new AnonymousClass3(null), 3, null);
            MifareTicketingV2.this.topupBalanceCardJob = BuildersKt__Builders_commonKt.launch$default(coroutineScope, null, null, new AnonymousClass4(null), 3, null);
            MifareTicketingV2.this.redeemTicketJob = BuildersKt__Builders_commonKt.launch$default(coroutineScope, null, null, new AnonymousClass5(null), 3, null);
            MifareTicketingV2.this.deductBalanceCardJob = BuildersKt__Builders_commonKt.launch$default(coroutineScope, null, null, new AnonymousClass6(null), 3, null);
            MifareTicketingV2.this.refundCardJob = BuildersKt__Builders_commonKt.launch$default(coroutineScope, null, null, new AnonymousClass7(null), 3, null);
            MifareTicketingV2.this.refundDepositBalanceCardJob = BuildersKt__Builders_commonKt.launch$default(coroutineScope, null, null, new AnonymousClass8(null), 3, null);
            MifareTicketingV2.this.readMifareCardAllBlockJob = BuildersKt__Builders_commonKt.launch$default(coroutineScope, null, null, new AnonymousClass9(null), 3, null);
            return Unit.INSTANCE;
        }

        @Metadata(d1 = {"\u0000\n\n\u0000\n\u0002\u0010\u0002\n\u0002\u0018\u0002\u0010\u0000\u001a\u00020\u0001*\u00020\u0002H\u008a@"}, d2 = {"<anonymous>", "", "Lkotlinx/coroutines/CoroutineScope;"}, k = 3, mv = {1, 6, 0}, xi = 48)
        @DebugMetadata(c = "id.mdd.mifare_mdd_lib.MifareTicketingV2$1$2", f = "MifareTicketingV2.kt", i = {}, l = {}, m = "invokeSuspend", n = {}, s = {})
        static final class AnonymousClass2 extends SuspendLambda implements Function2<CoroutineScope, Continuation<? super Unit>, Object> {
            int label;

            AnonymousClass2(Continuation<? super AnonymousClass2> continuation) {
                super(2, continuation);
            }

            @Override
            public final Continuation<Unit> create(Object obj, Continuation<?> continuation) {
                return new AnonymousClass2(continuation);
            }

            @Override
            public final Object invoke(CoroutineScope coroutineScope, Continuation<? super Unit> continuation) {
                return ((AnonymousClass2) create(coroutineScope, continuation)).invokeSuspend(Unit.INSTANCE);
            }

            @Override
            public final Object invokeSuspend(Object obj) throws Throwable {
                IntrinsicsKt.getCOROUTINE_SUSPENDED();
                if (this.label != 0) {
                    throw new IllegalStateException("call to 'resume' before 'invoke' with coroutine");
                }
                ResultKt.throwOnFailure(obj);
                return Unit.INSTANCE;
            }
        }

        @Metadata(d1 = {"\u0000\n\n\u0000\n\u0002\u0010\u0002\n\u0002\u0018\u0002\u0010\u0000\u001a\u00020\u0001*\u00020\u0002H\u008a@"}, d2 = {"<anonymous>", "", "Lkotlinx/coroutines/CoroutineScope;"}, k = 3, mv = {1, 6, 0}, xi = 48)
        @DebugMetadata(c = "id.mdd.mifare_mdd_lib.MifareTicketingV2$1$3", f = "MifareTicketingV2.kt", i = {}, l = {}, m = "invokeSuspend", n = {}, s = {})
        static final class AnonymousClass3 extends SuspendLambda implements Function2<CoroutineScope, Continuation<? super Unit>, Object> {
            int label;

            AnonymousClass3(Continuation<? super AnonymousClass3> continuation) {
                super(2, continuation);
            }

            @Override
            public final Continuation<Unit> create(Object obj, Continuation<?> continuation) {
                return new AnonymousClass3(continuation);
            }

            @Override
            public final Object invoke(CoroutineScope coroutineScope, Continuation<? super Unit> continuation) {
                return ((AnonymousClass3) create(coroutineScope, continuation)).invokeSuspend(Unit.INSTANCE);
            }

            @Override
            public final Object invokeSuspend(Object obj) throws Throwable {
                IntrinsicsKt.getCOROUTINE_SUSPENDED();
                if (this.label != 0) {
                    throw new IllegalStateException("call to 'resume' before 'invoke' with coroutine");
                }
                ResultKt.throwOnFailure(obj);
                return Unit.INSTANCE;
            }
        }

        @Metadata(d1 = {"\u0000\n\n\u0000\n\u0002\u0010\u0002\n\u0002\u0018\u0002\u0010\u0000\u001a\u00020\u0001*\u00020\u0002H\u008a@"}, d2 = {"<anonymous>", "", "Lkotlinx/coroutines/CoroutineScope;"}, k = 3, mv = {1, 6, 0}, xi = 48)
        @DebugMetadata(c = "id.mdd.mifare_mdd_lib.MifareTicketingV2$1$4", f = "MifareTicketingV2.kt", i = {}, l = {}, m = "invokeSuspend", n = {}, s = {})
        static final class AnonymousClass4 extends SuspendLambda implements Function2<CoroutineScope, Continuation<? super Unit>, Object> {
            int label;

            AnonymousClass4(Continuation<? super AnonymousClass4> continuation) {
                super(2, continuation);
            }

            @Override
            public final Continuation<Unit> create(Object obj, Continuation<?> continuation) {
                return new AnonymousClass4(continuation);
            }

            @Override
            public final Object invoke(CoroutineScope coroutineScope, Continuation<? super Unit> continuation) {
                return ((AnonymousClass4) create(coroutineScope, continuation)).invokeSuspend(Unit.INSTANCE);
            }

            @Override
            public final Object invokeSuspend(Object obj) throws Throwable {
                IntrinsicsKt.getCOROUTINE_SUSPENDED();
                if (this.label != 0) {
                    throw new IllegalStateException("call to 'resume' before 'invoke' with coroutine");
                }
                ResultKt.throwOnFailure(obj);
                return Unit.INSTANCE;
            }
        }

        @Metadata(d1 = {"\u0000\n\n\u0000\n\u0002\u0010\u0002\n\u0002\u0018\u0002\u0010\u0000\u001a\u00020\u0001*\u00020\u0002H\u008a@"}, d2 = {"<anonymous>", "", "Lkotlinx/coroutines/CoroutineScope;"}, k = 3, mv = {1, 6, 0}, xi = 48)
        @DebugMetadata(c = "id.mdd.mifare_mdd_lib.MifareTicketingV2$1$5", f = "MifareTicketingV2.kt", i = {}, l = {}, m = "invokeSuspend", n = {}, s = {})
        static final class AnonymousClass5 extends SuspendLambda implements Function2<CoroutineScope, Continuation<? super Unit>, Object> {
            int label;

            AnonymousClass5(Continuation<? super AnonymousClass5> continuation) {
                super(2, continuation);
            }

            @Override
            public final Continuation<Unit> create(Object obj, Continuation<?> continuation) {
                return new AnonymousClass5(continuation);
            }

            @Override
            public final Object invoke(CoroutineScope coroutineScope, Continuation<? super Unit> continuation) {
                return ((AnonymousClass5) create(coroutineScope, continuation)).invokeSuspend(Unit.INSTANCE);
            }

            @Override
            public final Object invokeSuspend(Object obj) throws Throwable {
                IntrinsicsKt.getCOROUTINE_SUSPENDED();
                if (this.label != 0) {
                    throw new IllegalStateException("call to 'resume' before 'invoke' with coroutine");
                }
                ResultKt.throwOnFailure(obj);
                return Unit.INSTANCE;
            }
        }

        @Metadata(d1 = {"\u0000\n\n\u0000\n\u0002\u0010\u0002\n\u0002\u0018\u0002\u0010\u0000\u001a\u00020\u0001*\u00020\u0002H\u008a@"}, d2 = {"<anonymous>", "", "Lkotlinx/coroutines/CoroutineScope;"}, k = 3, mv = {1, 6, 0}, xi = 48)
        @DebugMetadata(c = "id.mdd.mifare_mdd_lib.MifareTicketingV2$1$6", f = "MifareTicketingV2.kt", i = {}, l = {}, m = "invokeSuspend", n = {}, s = {})
        static final class AnonymousClass6 extends SuspendLambda implements Function2<CoroutineScope, Continuation<? super Unit>, Object> {
            int label;

            AnonymousClass6(Continuation<? super AnonymousClass6> continuation) {
                super(2, continuation);
            }

            @Override
            public final Continuation<Unit> create(Object obj, Continuation<?> continuation) {
                return new AnonymousClass6(continuation);
            }

            @Override
            public final Object invoke(CoroutineScope coroutineScope, Continuation<? super Unit> continuation) {
                return ((AnonymousClass6) create(coroutineScope, continuation)).invokeSuspend(Unit.INSTANCE);
            }

            @Override
            public final Object invokeSuspend(Object obj) throws Throwable {
                IntrinsicsKt.getCOROUTINE_SUSPENDED();
                if (this.label != 0) {
                    throw new IllegalStateException("call to 'resume' before 'invoke' with coroutine");
                }
                ResultKt.throwOnFailure(obj);
                return Unit.INSTANCE;
            }
        }

        @Metadata(d1 = {"\u0000\n\n\u0000\n\u0002\u0010\u0002\n\u0002\u0018\u0002\u0010\u0000\u001a\u00020\u0001*\u00020\u0002H\u008a@"}, d2 = {"<anonymous>", "", "Lkotlinx/coroutines/CoroutineScope;"}, k = 3, mv = {1, 6, 0}, xi = 48)
        @DebugMetadata(c = "id.mdd.mifare_mdd_lib.MifareTicketingV2$1$7", f = "MifareTicketingV2.kt", i = {}, l = {}, m = "invokeSuspend", n = {}, s = {})
        static final class AnonymousClass7 extends SuspendLambda implements Function2<CoroutineScope, Continuation<? super Unit>, Object> {
            int label;

            AnonymousClass7(Continuation<? super AnonymousClass7> continuation) {
                super(2, continuation);
            }

            @Override
            public final Continuation<Unit> create(Object obj, Continuation<?> continuation) {
                return new AnonymousClass7(continuation);
            }

            @Override
            public final Object invoke(CoroutineScope coroutineScope, Continuation<? super Unit> continuation) {
                return ((AnonymousClass7) create(coroutineScope, continuation)).invokeSuspend(Unit.INSTANCE);
            }

            @Override
            public final Object invokeSuspend(Object obj) throws Throwable {
                IntrinsicsKt.getCOROUTINE_SUSPENDED();
                if (this.label != 0) {
                    throw new IllegalStateException("call to 'resume' before 'invoke' with coroutine");
                }
                ResultKt.throwOnFailure(obj);
                return Unit.INSTANCE;
            }
        }

        @Metadata(d1 = {"\u0000\n\n\u0000\n\u0002\u0010\u0002\n\u0002\u0018\u0002\u0010\u0000\u001a\u00020\u0001*\u00020\u0002H\u008a@"}, d2 = {"<anonymous>", "", "Lkotlinx/coroutines/CoroutineScope;"}, k = 3, mv = {1, 6, 0}, xi = 48)
        @DebugMetadata(c = "id.mdd.mifare_mdd_lib.MifareTicketingV2$1$8", f = "MifareTicketingV2.kt", i = {}, l = {}, m = "invokeSuspend", n = {}, s = {})
        static final class AnonymousClass8 extends SuspendLambda implements Function2<CoroutineScope, Continuation<? super Unit>, Object> {
            int label;

            AnonymousClass8(Continuation<? super AnonymousClass8> continuation) {
                super(2, continuation);
            }

            @Override
            public final Continuation<Unit> create(Object obj, Continuation<?> continuation) {
                return new AnonymousClass8(continuation);
            }

            @Override
            public final Object invoke(CoroutineScope coroutineScope, Continuation<? super Unit> continuation) {
                return ((AnonymousClass8) create(coroutineScope, continuation)).invokeSuspend(Unit.INSTANCE);
            }

            @Override
            public final Object invokeSuspend(Object obj) throws Throwable {
                IntrinsicsKt.getCOROUTINE_SUSPENDED();
                if (this.label != 0) {
                    throw new IllegalStateException("call to 'resume' before 'invoke' with coroutine");
                }
                ResultKt.throwOnFailure(obj);
                return Unit.INSTANCE;
            }
        }

        @Metadata(d1 = {"\u0000\n\n\u0000\n\u0002\u0010\u0002\n\u0002\u0018\u0002\u0010\u0000\u001a\u00020\u0001*\u00020\u0002H\u008a@"}, d2 = {"<anonymous>", "", "Lkotlinx/coroutines/CoroutineScope;"}, k = 3, mv = {1, 6, 0}, xi = 48)
        @DebugMetadata(c = "id.mdd.mifare_mdd_lib.MifareTicketingV2$1$9", f = "MifareTicketingV2.kt", i = {}, l = {}, m = "invokeSuspend", n = {}, s = {})
        static final class AnonymousClass9 extends SuspendLambda implements Function2<CoroutineScope, Continuation<? super Unit>, Object> {
            int label;

            AnonymousClass9(Continuation<? super AnonymousClass9> continuation) {
                super(2, continuation);
            }

            @Override
            public final Continuation<Unit> create(Object obj, Continuation<?> continuation) {
                return new AnonymousClass9(continuation);
            }

            @Override
            public final Object invoke(CoroutineScope coroutineScope, Continuation<? super Unit> continuation) {
                return ((AnonymousClass9) create(coroutineScope, continuation)).invokeSuspend(Unit.INSTANCE);
            }

            @Override
            public final Object invokeSuspend(Object obj) throws Throwable {
                IntrinsicsKt.getCOROUTINE_SUSPENDED();
                if (this.label != 0) {
                    throw new IllegalStateException("call to 'resume' before 'invoke' with coroutine");
                }
                ResultKt.throwOnFailure(obj);
                return Unit.INSTANCE;
            }
        }
    }

    public final int getFTimeOut() {
        return this.fTimeOut;
    }

    public final void setFTimeOut(int i) {
        this.fTimeOut = i;
    }

    public final boolean getCancelConfirmation() {
        return this.cancelConfirmation;
    }

    public final void setCancelConfirmation(boolean z) {
        this.cancelConfirmation = z;
    }

    public final boolean getAcceptConfirmation() {
        return this.acceptConfirmation;
    }

    public final void setAcceptConfirmation(boolean z) {
        this.acceptConfirmation = z;
    }

    public final TicketingResult getLastResult() {
        return this.lastResult;
    }

    public final void setLastResult(TicketingResult ticketingResult) {
        Intrinsics.checkNotNullParameter(ticketingResult, "<set-?>");
        this.lastResult = ticketingResult;
    }

    public final Ticket getLastCard() {
        return this.lastCard;
    }

    public final void setLastCard(Ticket ticket) {
        Intrinsics.checkNotNullParameter(ticket, "<set-?>");
        this.lastCard = ticket;
    }

    public final Ticket getLastCardBeforePerso() {
        return this.lastCardBeforePerso;
    }

    public final void setLastCardBeforePerso(Ticket ticket) {
        Intrinsics.checkNotNullParameter(ticket, "<set-?>");
        this.lastCardBeforePerso = ticket;
    }

    private final boolean getTicketListAndQty(String libFn, int[] errorCode, TicketingResult result) {
        ArrayList arrayList = new ArrayList();
        String[] strArr = new String[1];
        this.lib.getCallback().onProcessRunnning(libFn, "mddTicketingGateGetData", "Try GetTicketList");
        mddMoneyLib mddLib = this.lib.getMddLib();
        Intrinsics.checkNotNull(mddLib);
        if (!mddLib.mddTicketingGateGetData(strArr, new String[1], errorCode)) {
            result.setCode(TicketingCode.ERROR_GET_TICKET_LIST);
            result.setReaderCode(errorCode[0]);
            String string = Integer.toString(result.getReaderCode(), CharsKt.checkRadix(16));
            Intrinsics.checkNotNullExpressionValue(string, "toString(this, checkRadix(radix))");
            result.setMessage(Intrinsics.stringPlus("Get TicketList Error ", string));
            return false;
        }
        String str = strArr[0];
        Intrinsics.checkNotNull(str);
        List<String> listChunked = MifareTicketingKt.chunked(str, 2);
        this.lib.getCallback().onProcessRunnning(libFn, "mddTicketingGateGetData", "Success", Intrinsics.stringPlus("listTicketCode ", listChunked));
        for (String str2 : listChunked) {
            if (!Intrinsics.areEqual(str2, "FF")) {
                this.lib.getCallback().onProcessRunnning(libFn, "mddTicketingGateGetQuotas", Intrinsics.stringPlus("Try GetQty TicketCode ", str2));
                mddMoneyLib mddLib2 = this.lib.getMddLib();
                Integer numValueOf = mddLib2 == null ? null : Integer.valueOf(mddLib2.mddTicketingGateGetQuotas(Integer.parseInt(str2, CharsKt.checkRadix(16)), this.cSessionId, errorCode));
                this.lib.getCallback().onProcessRunnning(libFn, "mddTicketingGateGetQuotas", "TicketCode " + str2 + ", Qty " + numValueOf);
                int i = Integer.parseInt(str2, CharsKt.checkRadix(16));
                Intrinsics.checkNotNull(numValueOf);
                arrayList.add(new Gate(i, numValueOf.intValue()));
            }
        }
        this.lastCard.setListGate(arrayList);
        result.setTicket(this.lastCard);
        return true;
    }

    private final boolean getRegDB(String libFn, int[] errorCode, TicketingResult result) {
        String[] strArr = new String[1];
        this.lib.getCallback().onProcessRunnning(libFn, "mddTicketingGetRegDbJNI", "Try mddTicketingGetRegDbJNI");
        mddMoneyLib mddLib = this.lib.getMddLib();
        Intrinsics.checkNotNull(mddLib);
        if (!mddLib.mddTicketingGetRegDbJNI(strArr, errorCode)) {
            result.setCode(TicketingCode.ERROR_GET_REG_DB);
            result.setReaderCode(errorCode[0]);
            String string = Integer.toString(result.getReaderCode(), CharsKt.checkRadix(16));
            Intrinsics.checkNotNullExpressionValue(string, "toString(this, checkRadix(radix))");
            result.setMessage(Intrinsics.stringPlus("Get REG DB Error ", string));
            return false;
        }
        this.lastCard.setRegDb(String.valueOf(strArr[0]));
        result.setTicket(this.lastCard);
        this.lib.getCallback().onProcessRunnning(libFn, "mddTicketingGetRegDbJNI", "Success", Intrinsics.stringPlus("REG DB: ", this.lastCard.getRegDb()));
        return true;
    }

    static boolean checkHostValidation$default(MifareTicketingV2 mifareTicketingV2, String str, boolean z, boolean z2, boolean z3, boolean z4, boolean z5, TicketingResult ticketingResult, int i, Object obj) {
        return mifareTicketingV2.checkHostValidation(str, z, z2, z3, z4, (i & 32) != 0 ? false : z5, ticketingResult);
    }

    private final boolean checkHostValidation(String libFn, boolean isCheckValidation, boolean isCheckMinExpiry, boolean isCheckListHistory, boolean isGetExpCardFromHostValidation, boolean isGetExtendedExpCardFromHostValidation, TicketingResult result) {
        this.lib.getCallback().onProcessRunnning(libFn, "", Intrinsics.stringPlus("isCheckValidation ", Boolean.valueOf(isCheckValidation)), "Try validateMifareCard");
        if (isCheckValidation) {
            MifareTicketing mifareTicketing = this.lib;
            String cardNumber = this.lastCard.getCardNumber();
            String strSubstring = this.lastCard.getCardUid().substring(0, 8);
            Intrinsics.checkNotNullExpressionValue(strSubstring, "this as java.lang.String…ing(startIndex, endIndex)");
            String strValidateMifareCard = mifareTicketing.validateMifareCard(cardNumber, strSubstring);
            this.lib.getCallback().onProcessRunnning(libFn, "", Intrinsics.stringPlus("hostValidationResult ", strValidateMifareCard));
            List listSplit$default = StringsKt.split$default((CharSequence) strValidateMifareCard, new String[]{","}, false, 0, 6, (Object) null);
            if (!StringsKt.equals((String) listSplit$default.get(0), "isValid", true)) {
                result.setCode(TicketingCode.ERROR_INVALID_CARD);
                result.setReaderCode(5);
                result.setMessage("Host Validation Failed");
                return false;
            }
            this.lib.getCallback().onProcessRunnning(libFn, "", Intrinsics.stringPlus("isGetExpCardFromHostValidation ", Boolean.valueOf(isGetExpCardFromHostValidation)));
            if (isGetExpCardFromHostValidation) {
                if (listSplit$default.size() > 2) {
                    this.hostCardExpirity = this.cSessionId + Integer.parseInt((String) listSplit$default.get(2));
                } else {
                    result.setCode(TicketingCode.ERROR_HOST_VALIDATION_FAILED);
                    result.setReaderCode(65535);
                    result.setMessage(Intrinsics.stringPlus("Host Validation Failed, size Result < 2 => ", Integer.valueOf(listSplit$default.size())));
                    return false;
                }
            }
            this.lib.getCallback().onProcessRunnning(libFn, "", Intrinsics.stringPlus("isGetExtendedExpCardFromHostValidation ", Boolean.valueOf(isGetExtendedExpCardFromHostValidation)));
            if (isGetExtendedExpCardFromHostValidation) {
                if (listSplit$default.size() > 3) {
                    this.hostCardExtendExpirity = Integer.parseInt((String) listSplit$default.get(2));
                } else {
                    result.setCode(TicketingCode.ERROR_HOST_VALIDATION_FAILED);
                    result.setReaderCode(65535);
                    result.setMessage(Intrinsics.stringPlus("Host Validation Failed, size Result < 3 => ", Integer.valueOf(listSplit$default.size())));
                    return false;
                }
            }
            this.lib.getCallback().onProcessRunnning(libFn, "", Intrinsics.stringPlus("isCheckMinExpiry ", Boolean.valueOf(isCheckMinExpiry)));
            if (isCheckMinExpiry) {
                this.lib.getCallback().onProcessRunnning(libFn, "", "Try validateMinExpiryCard");
                if (!this.lib.validateMinExpiryCard(this.lastCard)) {
                    result.setCode(TicketingCode.ERROR_BROKEN_CARD);
                    result.setReaderCode(20489);
                    result.setMessage("BROKEN CARD");
                    return false;
                }
            }
            this.lib.getCallback().onProcessRunnning(libFn, "", Intrinsics.stringPlus("isCheckListHistory ", Boolean.valueOf(isCheckListHistory)));
            if (isCheckListHistory) {
                this.lib.getCallback().onProcessRunnning(libFn, "", "Try getCardHistory");
                ApiUtils apiUtils = this.lib.getApiUtils();
                String cardNumber2 = this.lastCard.getCardNumber();
                Intrinsics.checkNotNull(cardNumber2);
                List<DataCard> cardHistoryRequest = apiUtils.getCardHistoryRequest(cardNumber2, "5");
                if (cardHistoryRequest != null) {
                    this.lastCard.setHistoryCard(cardHistoryRequest);
                    result.setTicket(this.lastCard);
                }
                this.lib.getCallback().onProcessRunnning(libFn, "", Intrinsics.stringPlus("getCardHistory: ", cardHistoryRequest));
            }
        }
        return true;
    }

    private final boolean getCardInfoNative(String libFn, int[] errorCode, TicketingResult result) {
        int[] iArr = new int[1];
        int[] iArr2 = new int[1];
        int[] iArr3 = new int[1];
        int[] iArr4 = new int[1];
        int[] iArr5 = new int[1];
        int[] iArr6 = new int[1];
        String[] strArr = new String[1];
        String[] strArr2 = new String[1];
        this.lib.getCallback().onProcessRunnning(libFn, "mddTicketingCardInfoJNI", "Try GetCardInfo");
        mddMoneyLib mddLib = this.lib.getMddLib();
        Intrinsics.checkNotNull(mddLib);
        if (!mddLib.mddTicketingCardInfoJNI(strArr, iArr, iArr2, new int[1], iArr3, iArr4, strArr2, iArr5, iArr6, errorCode)) {
            result.setCode(TicketingCode.ERROR_CARD_INFO);
            result.setReaderCode(errorCode[0]);
            String string = Integer.toString(errorCode[0], CharsKt.checkRadix(16));
            Intrinsics.checkNotNullExpressionValue(string, "toString(this, checkRadix(radix))");
            result.setMessage(Intrinsics.stringPlus("CardInfoError: ", string));
            return false;
        }
        int iM491constructorimpl = UInt.m491constructorimpl(iArr3[0]);
        int iM491constructorimpl2 = UInt.m491constructorimpl(iArr4[0]);
        Ticket ticket = this.lastCard;
        String str = strArr2[0];
        Intrinsics.checkNotNull(str);
        ticket.setName(str);
        this.lastCard.setCardExpirity(MifareTicketing$$ExternalSyntheticBackport0.m(iM491constructorimpl, 10));
        this.lastCard.setTicketExpirity(MifareTicketing$$ExternalSyntheticBackport0.m(iM491constructorimpl2, 10));
        this.lastCard.setDeposit(iArr5[0]);
        this.lastCard.setMinBalance(iArr6[0]);
        this.lastCard.setPoint(iArr2[0]);
        this.lastCard.setBalance(iArr[0]);
        this.lastCard.setCardNumber(String.valueOf(strArr[0]));
        Ticket ticket2 = this.lastCard;
        String str2 = this.lib.getInitParameter().get("mifare_mid");
        if (str2 == null) {
            str2 = "0000000000000000";
        }
        ticket2.setBankMid(str2);
        Ticket ticket3 = this.lastCard;
        String str3 = this.lib.getInitParameter().get("mifare_tid");
        ticket3.setBankTid(str3 != null ? str3 : "0000000000000000");
        String cardNumber = this.lastCard.getCardNumber();
        Integer numValueOf = null;
        if (cardNumber != null) {
            String strSubstring = cardNumber.substring(6, 8);
            Intrinsics.checkNotNullExpressionValue(strSubstring, "this as java.lang.String…ing(startIndex, endIndex)");
            if (strSubstring != null) {
                numValueOf = Integer.valueOf(Integer.parseInt(strSubstring));
            }
        }
        int iIntValue = numValueOf.intValue();
        this.lastCard.setMember(90 <= iIntValue && iIntValue < 100);
        result.setTicket(this.lastCard);
        this.lib.getCallback().onProcessRunnning(libFn, "mddTicketingCardInfoJNI", "Success", Intrinsics.stringPlus("GetCardInfo ", this.lastCard));
        return true;
    }

    private final boolean getCardType(String libFn, int[] errorCode, TicketingResult result) {
        int[] iArr = {this.fCardType};
        this.lib.getCallback().onProcessRunnning(libFn, "mddTicketingGetCardType", "Try GetCardType");
        mddMoneyLib mddLib = this.lib.getMddLib();
        Intrinsics.checkNotNull(mddLib);
        if (!mddLib.mddTicketingGetCardType(iArr, errorCode)) {
            result.setCode(TicketingCode.ERROR_GET_CARD_TYPE);
            result.setReaderCode(errorCode[0]);
            result.setMessage("Error Get Card Type");
            return false;
        }
        this.lastCard.setCardType(iArr[0]);
        this.lib.getCallback().onProcessRunnning(libFn, "mddTicketingGetCardType", "SUCCESS", Intrinsics.stringPlus("Result GetCardType cardType: ", Integer.valueOf(iArr[0])));
        return true;
    }

    private final boolean findCard(String libFn, int timeout, TicketingResult result) {
        byte[] bArr = new byte[16];
        byte[] bArr2 = new byte[1];
        int[] iArr = {OrganicDriver.CARDTYPE_MIFARE};
        this.lib.getCallback().onProcessRunnning(libFn, "findCard", "Try Detect Card " + timeout + " ms");
        readerLib myReader = this.lib.getMyReader();
        Intrinsics.checkNotNull(myReader);
        if (!myReader.findCard(timeout, bArr, bArr2, iArr)) {
            result.setCode(TicketingCode.ERROR_CARD_NOT_FOUND);
            result.setReaderCode(65488);
            result.setMessage("Card Not Found");
            return false;
        }
        this.fCardType = iArr[0];
        Ticket emptyTicket = Ticket.INSTANCE.getEmptyTicket();
        this.lastCard = emptyTicket;
        String strByteArrayToHexString = utilsLib.ByteArrayToHexString(bArr);
        Intrinsics.checkNotNullExpressionValue(strByteArrayToHexString, "ByteArrayToHexString(uid)");
        emptyTicket.setCardUid(strByteArrayToHexString);
        this.lib.getCallback().onProcessRunnning(libFn, "findCard", "Success", "Result findCard uid:" + ByteString.of(bArr, 0, 16) + ", uidlen:" + ((int) bArr2[0]) + ", fCardType:" + this.fCardType);
        readerLib myReader2 = this.lib.getMyReader();
        Intrinsics.checkNotNull(myReader2);
        myReader2.beep();
        result.setTicket(this.lastCard);
        return true;
    }

    private final void raiseAppTrxCounter(String libFn, int[] errorCode) throws Exception {
        long[] jArr = new long[1];
        long[] jArr2 = new long[1];
        this.lib.getCallback().onProcessRunnning(libFn, "mddTicketingAppCounterGetInc", "Try mddTicketingAppCounterGetInc");
        mddMoneyLib mddLib = this.lib.getMddLib();
        Intrinsics.checkNotNull(mddLib);
        this.lib.getCallback().onProcessRunnning(libFn, "mddTicketingAppCounterGetInc", "isSuccessAppCounter " + mddLib.mddTicketingAppCounterGetInc(true, jArr2, errorCode) + ", " + jArr2[0]);
        this.lib.getCallback().onProcessRunnning(libFn, "mddTicketingAppCounterTrxInc", "Try mddTicketingAppCounterTrxInc");
        mddMoneyLib mddLib2 = this.lib.getMddLib();
        Intrinsics.checkNotNull(mddLib2);
        this.lib.getCallback().onProcessRunnning(libFn, "mddTicketingAppCounterTrxInc", "isSuccessTrxCounter " + mddLib2.mddTicketingAppCounterTrxInc(true, jArr, errorCode) + ", " + jArr[0]);
    }

    private final boolean setCardType(String libFn, int cardType, int[] errorCode) throws Exception {
        this.lib.getCallback().onProcessRunnning(libFn, "mddTicketingSetCardType", Intrinsics.stringPlus("Try Set Card Type ", Integer.valueOf(cardType)));
        mddMoneyLib mddLib = this.lib.getMddLib();
        Intrinsics.checkNotNull(mddLib);
        boolean zMddTicketingSetCardType = mddLib.mddTicketingSetCardType(cardType, errorCode);
        if (!zMddTicketingSetCardType) {
            MifareTicketingCallback callback = this.lib.getCallback();
            String string = Integer.toString(errorCode[0], CharsKt.checkRadix(16));
            Intrinsics.checkNotNullExpressionValue(string, "toString(this, checkRadix(radix))");
            callback.onProcessRunnning(libFn, "mddTicketingSetCardType", Intrinsics.stringPlus("ERROR 0x", string));
        }
        return zMddTicketingSetCardType;
    }

    @Metadata(d1 = {"\u0000\n\n\u0000\n\u0002\u0018\u0002\n\u0002\u0018\u0002\u0010\u0000\u001a\u00020\u0001*\u00020\u0002H\u008a@"}, d2 = {"<anonymous>", "Lid/mdd/mifare_mdd_lib/model/TicketingResult;", "Lkotlinx/coroutines/CoroutineScope;"}, k = 3, mv = {1, 6, 0}, xi = 48)
    @DebugMetadata(c = "id.mdd.mifare_mdd_lib.MifareTicketingV2$getCardInfo$1", f = "MifareTicketingV2.kt", i = {}, l = {}, m = "invokeSuspend", n = {}, s = {})
    static final class C00661 extends SuspendLambda implements Function2<CoroutineScope, Continuation<? super TicketingResult>, Object> {
        final boolean $isCheckValidation;
        int label;

        C00661(boolean z, Continuation<? super C00661> continuation) {
            super(2, continuation);
            this.$isCheckValidation = z;
        }

        @Override
        public final Continuation<Unit> create(Object obj, Continuation<?> continuation) {
            return MifareTicketingV2.this.new C00661(this.$isCheckValidation, continuation);
        }

        @Override
        public final Object invoke(CoroutineScope coroutineScope, Continuation<? super TicketingResult> continuation) {
            return ((C00661) create(coroutineScope, continuation)).invokeSuspend(Unit.INSTANCE);
        }

        @Override
        public final Object invokeSuspend(Object obj) throws Throwable {
            IntrinsicsKt.getCOROUTINE_SUSPENDED();
            if (this.label != 0) {
                throw new IllegalStateException("call to 'resume' before 'invoke' with coroutine");
            }
            ResultKt.throwOnFailure(obj);
            return MifareTicketingV2.this.getAllInfoTicket(this.$isCheckValidation);
        }
    }

    public final void getCardInfo(boolean isSync, final boolean isCheckValidation) {
        if (isSync) {
            TicketingResult ticketingResult = (TicketingResult) BuildersKt__BuildersKt.runBlocking$default(null, new C00661(isCheckValidation, null), 1, null);
            this.lastResult = ticketingResult;
            if (ticketingResult.getCode() == TicketingCode.NO_ERROR) {
                this.lib.getCallback().onSuccessGetAllInfoTicket(this.lastResult.getTicket());
                return;
            } else {
                this.lib.getCallback().onErrorOperation(this.lastResult.getMessage(), String.valueOf(this.lastResult.getReaderCode()));
                return;
            }
        }
        if (this.getCardInfoJob.isActive()) {
            return;
        }
        this.mExecutors.execute(new Runnable() {
            @Override
            public final void run() throws InterruptedException {
                MifareTicketingV2.m365getCardInfo$lambda0(this.f$0, isCheckValidation);
            }
        });
    }

    public static final void m365getCardInfo$lambda0(MifareTicketingV2 mifareTicketingV2, boolean z) throws InterruptedException {
        Intrinsics.checkNotNullParameter(mifareTicketingV2, "this$0");
        BuildersKt__BuildersKt.runBlocking$default(null, new MifareTicketingV2$getCardInfo$2$1(mifareTicketingV2, z, null), 1, null);
    }

    public final TicketingResult getAllInfoTicket(boolean isCheckValidation) {
        TicketingResult ticketingResult = new TicketingResult(null, 0, null, null, 15, null);
        ticketingResult.setCode(TicketingCode.ERROR_CARD_INFO);
        int[] iArr = new int[1];
        this.cSessionId = (int) (new Date().getTime() / ((long) 1000));
        try {
            if (!findCard("getAllInfoTicket", this.fTimeOut, ticketingResult) || !getCardType("getAllInfoTicket", iArr, ticketingResult) || !getCardInfoNative("getAllInfoTicket", iArr, ticketingResult) || !getRegDB("getAllInfoTicket", iArr, ticketingResult) || !checkHostValidation$default(this, "getAllInfoTicket", isCheckValidation, true, true, false, false, ticketingResult, 32, null) || !getTicketListAndQty("getAllInfoTicket", iArr, ticketingResult)) {
                return ticketingResult;
            }
            ticketingResult.setCode(TicketingCode.NO_ERROR);
            readerLib myReader = this.lib.getMyReader();
            Intrinsics.checkNotNull(myReader);
            myReader.beep();
            readerLib myReader2 = this.lib.getMyReader();
            Intrinsics.checkNotNull(myReader2);
            myReader2.beep();
            return ticketingResult;
        } catch (Exception e) {
            ticketingResult.setCode(TicketingCode.ERROR_CARD_INFO);
            ticketingResult.setReaderCode(iArr[0]);
            StringBuilder sb = new StringBuilder("Failed Get Card Info readerCode: ");
            String string = Integer.toString(ticketingResult.getReaderCode(), CharsKt.checkRadix(16));
            Intrinsics.checkNotNullExpressionValue(string, "toString(this, checkRadix(radix))");
            ticketingResult.setMessage(sb.append(string).append(", Ex: ").append(e).toString());
            return ticketingResult;
        }
    }

    public final void postPersoCardPOS(final String name, final String regDb, final int expirity, final int version, final int deposit, final int minBalance) {
        Intrinsics.checkNotNullParameter(name, "name");
        Intrinsics.checkNotNullParameter(regDb, "regDb");
        if (this.postPersoCardPOSJob.isActive()) {
            return;
        }
        this.mExecutors.execute(new Runnable() {
            @Override
            public final void run() throws InterruptedException {
                MifareTicketingV2.m366postPersoCardPOS$lambda1(this.f$0, name, regDb, expirity, version, deposit, minBalance);
            }
        });
    }

    public static final void m366postPersoCardPOS$lambda1(MifareTicketingV2 mifareTicketingV2, String str, String str2, int i, int i2, int i3, int i4) throws InterruptedException {
        Intrinsics.checkNotNullParameter(mifareTicketingV2, "this$0");
        Intrinsics.checkNotNullParameter(str, "$name");
        Intrinsics.checkNotNullParameter(str2, "$regDb");
        BuildersKt__BuildersKt.runBlocking$default(null, new MifareTicketingV2$postPersoCardPOS$1$1(mifareTicketingV2, str, str2, i, i2, i3, i4, null), 1, null);
    }

    public final TicketingResult postPersoCardPOSTask(String name, String regDb, int expirity, int version, int deposit, int minBalance) {
        Object[] mddLib;
        TicketingResult ticketingResult = new TicketingResult(null, 0, null, null, 15, null);
        ticketingResult.setCode(TicketingCode.ERROR_POST_PERSO);
        this.cSessionId = (int) (new Date().getTime() / ((long) 1000));
        int[] iArr = new int[1];
        try {
            if (!findCard("postPersoCardPOSTask", this.fTimeOut, ticketingResult) || !getCardType("postPersoCardPOSTask", iArr, ticketingResult) || !getCardInfoNative("postPersoCardPOSTask", iArr, ticketingResult)) {
                return ticketingResult;
            }
            if (this.lastCard.getCardType() != 2) {
                ticketingResult.setCode(TicketingCode.ERROR_WRONG_CARD_TYPE);
                ticketingResult.setReaderCode(OrganicDriver.ERROR_CARD_TYPE);
                ticketingResult.getTicket().setCardExpirity(this.lastCard.getCardExpirity());
                ticketingResult.setMessage(Intrinsics.stringPlus("Wrong card type ", Integer.valueOf(this.lastCard.getCardType())));
                return ticketingResult;
            }
            if (!getRegDB("postPersoCardPOSTask", iArr, ticketingResult)) {
                return ticketingResult;
            }
            try {
                if (!checkHostValidation$default(this, "postPersoCardPOSTask", true, false, false, true, false, ticketingResult, 32, null)) {
                    return ticketingResult;
                }
                Ticket ticket = this.lastCard;
                this.lastCardBeforePerso = ticket.copy((268435328 & 1) != 0 ? ticket.cardUid : ticket.getCardUid(), (268435328 & 2) != 0 ? ticket.name : this.lastCard.getName(), (268435328 & 4) != 0 ? ticket.cardExpirity : this.lastCard.getCardExpirity(), (268435328 & 8) != 0 ? ticket.ticketExpirity : this.lastCard.getTicketExpirity(), (268435328 & 16) != 0 ? ticket.deposit : this.lastCard.getDeposit(), (268435328 & 32) != 0 ? ticket.minBalance : this.lastCard.getMinBalance(), (268435328 & 64) != 0 ? ticket.listGate : this.lastCard.getListGate(), (268435328 & WorkQueueKt.BUFFER_CAPACITY) != 0 ? ticket.regDb : null, (268435328 & Config.X_DENSITY) != 0 ? ticket.version : 0, (268435328 & 512) != 0 ? ticket.cardNumber : null, (268435328 & 1024) != 0 ? ticket.balance : 0, (268435328 & 2048) != 0 ? ticket.topupAmount : 0, (268435328 & ConstantsKt.DEFAULT_BLOCK_SIZE) != 0 ? ticket.amount : 0, (268435328 & ConstantsKt.DEFAULT_BUFFER_SIZE) != 0 ? ticket.point : 0, (268435328 & 16384) != 0 ? ticket.report : null, (268435328 & 32768) != 0 ? ticket.cardType : 0, (268435328 & 65536) != 0 ? ticket.bankType : 0, (268435328 & 131072) != 0 ? ticket.bankTypeStr : null, (268435328 & 262144) != 0 ? ticket.bankTid : null, (268435328 & 524288) != 0 ? ticket.bankMid : null, (268435328 & 1048576) != 0 ? ticket.benefitMember : null, (268435328 & 2097152) != 0 ? ticket.isMember : false, (268435328 & 4194304) != 0 ? ticket.historyCard : null, (268435328 & 8388608) != 0 ? ticket.listDataTicketRedeemed : null, (268435328 & 16777216) != 0 ? ticket.terminal : null, (268435328 & 33554432) != 0 ? ticket.trxReff : null, (268435328 & 67108864) != 0 ? ticket.cashOutOnly : false, (268435328 & 134217728) != 0 ? ticket.acak : 0L);
                this.lib.getCallback().onProcessRunnning("postPersoCardPOSTask", "mddTicketingSetPerso", Intrinsics.stringPlus("lastCardBeforePerso = ", this.lastCardBeforePerso), "Try TicketingSetPerso, param expirity from func (" + expirity + ") vs host (" + this.hostCardExpirity + ')');
                mddLib = this.lib.getMddLib();
                Intrinsics.checkNotNull(mddLib);
                try {
                    if (!mddLib.mddTicketingSetPerso(name, utilsLib.HexStringToByteArray(regDb), this.cSessionId, this.hostCardExpirity, version, deposit, minBalance, iArr)) {
                        ticketingResult.setCode(TicketingCode.ERROR_POST_PERSO);
                        ticketingResult.setReaderCode(iArr[0]);
                        String string = Integer.toString(iArr[0], CharsKt.checkRadix(16));
                        Intrinsics.checkNotNullExpressionValue(string, "toString(this, checkRadix(radix))");
                        ticketingResult.setMessage(Intrinsics.stringPlus("Set Perso Error 0x", string));
                        return ticketingResult;
                    }
                    setCardType("postPersoCardPOSTask", 3, iArr);
                    this.lib.getCallback().onProcessRunnning("postPersoCardPOSTask", "", "Try getCardInfoNative, after post-perso");
                    if (!getCardInfoNative("postPersoCardPOSTask", iArr, ticketingResult)) {
                        return ticketingResult;
                    }
                    this.lastCard.setRegDb(regDb);
                    ticketingResult.setTicket(this.lastCard);
                    ticketingResult.setCode(TicketingCode.NO_ERROR);
                    readerLib myReader = this.lib.getMyReader();
                    if (myReader != null) {
                        myReader.beep();
                    }
                    readerLib myReader2 = this.lib.getMyReader();
                    if (myReader2 != null) {
                        myReader2.beep();
                    }
                    return ticketingResult;
                } catch (Exception e) {
                    e = e;
                }
            } catch (Exception e2) {
                e = e2;
                mddLib = iArr;
            }
            ticketingResult.setCode(TicketingCode.ERROR_POST_PERSO);
            ticketingResult.setReaderCode(mddLib[0]);
            StringBuilder sb = new StringBuilder("Failed postPersoCardPOS readerCode: ");
            String string2 = Integer.toString(ticketingResult.getReaderCode(), CharsKt.checkRadix(16));
            Intrinsics.checkNotNullExpressionValue(string2, "toString(this, checkRadix(radix))");
            ticketingResult.setMessage(sb.append(string2).append(", Ex: ").append(e).toString());
            return ticketingResult;
        } catch (Exception e3) {
            e = e3;
            mddLib = iArr;
        }
    }

    public static void topupTicket$default(MifareTicketingV2 mifareTicketingV2, List list, String str, boolean z, boolean z2, int i, Object obj) {
        if ((i & 8) != 0) {
            z2 = false;
        }
        mifareTicketingV2.topupTicket(list, str, z, z2);
    }

    public final void topupTicket(final List<Gate> listGate, final String uid, final boolean isPosPerso, final boolean isMulti) {
        Intrinsics.checkNotNullParameter(listGate, "listGate");
        Intrinsics.checkNotNullParameter(uid, "uid");
        if (this.topupTicketJob.isActive()) {
            return;
        }
        this.mExecutors.execute(new Runnable() {
            @Override
            public final void run() throws InterruptedException {
                MifareTicketingV2.m373topupTicket$lambda2(this.f$0, listGate, uid, isPosPerso, isMulti);
            }
        });
    }

    public static final void m373topupTicket$lambda2(MifareTicketingV2 mifareTicketingV2, List list, String str, boolean z, boolean z2) throws InterruptedException {
        Intrinsics.checkNotNullParameter(mifareTicketingV2, "this$0");
        Intrinsics.checkNotNullParameter(list, "$listGate");
        Intrinsics.checkNotNullParameter(str, "$uid");
        BuildersKt__BuildersKt.runBlocking$default(null, new MifareTicketingV2$topupTicket$1$1(mifareTicketingV2, list, str, z, z2, null), 1, null);
    }

    public final Object topupTicketTask(List<Gate> list, String str, boolean z, boolean z2, Continuation<? super TicketingResult> continuation) throws Throwable {
        C00671 c00671;
        int[] iArr;
        int[] iArr2;
        TicketingResult ticketingResult;
        List<Gate> list2;
        boolean z3;
        String str2;
        MifareTicketingV2 mifareTicketingV2;
        String str3;
        if (continuation instanceof C00671) {
            c00671 = (C00671) continuation;
            if ((c00671.label & Integer.MIN_VALUE) != 0) {
                c00671.label -= Integer.MIN_VALUE;
            } else {
                c00671 = new C00671(continuation);
            }
        } else {
            c00671 = new C00671(continuation);
        }
        C00671 c00672 = c00671;
        Object obj = c00672.result;
        Object coroutine_suspended = IntrinsicsKt.getCOROUTINE_SUSPENDED();
        int i = c00672.label;
        if (i == 0) {
            ResultKt.throwOnFailure(obj);
            TicketingResult ticketingResult2 = new TicketingResult(null, 0, null, null, 15, null);
            ticketingResult2.setCode(TicketingCode.ERROR_TOPUP_TICKET);
            this.cSessionId = (int) (new Date().getTime() / ((long) 1000));
            int[] iArr3 = new int[1];
            try {
                if (!findCard("topupTicketTask", getFTimeOut(), ticketingResult2) || !getCardInfoNative("topupTicketTask", iArr3, ticketingResult2) || !getCardType("topupTicketTask", iArr3, ticketingResult2)) {
                    return ticketingResult2;
                }
                if (getLastCard().getCardType() != 3) {
                    try {
                        if (getLastCard().getCardType() != 4) {
                            ticketingResult2.setCode(TicketingCode.ERROR_WRONG_CARD_TYPE);
                            ticketingResult2.setReaderCode(OrganicDriver.ERROR_CARD_TYPE);
                            ticketingResult2.setMessage(Intrinsics.stringPlus("Wrong Card Type ", Boxing.boxInt(getLastCard().getCardType())));
                            return ticketingResult2;
                        }
                    } catch (Exception e) {
                        e = e;
                        iArr2 = iArr3;
                    }
                }
                iArr = iArr3;
                try {
                    if (!checkHostValidation("topupTicketTask", true, false, false, false, true, ticketingResult2)) {
                        return ticketingResult2;
                    }
                    if (Integer.parseInt(getLastCard().getTicketExpirity()) < this.cSessionId) {
                        this.lib.getCallback().onProcessRunnning("topupTicketTask", "", Intrinsics.stringPlus("Ticket Expired ", getLastCard().getTicketExpirity()));
                        mddMoneyLib mddLib = this.lib.getMddLib();
                        Intrinsics.checkNotNull(mddLib);
                        mddLib.mddTicketingGetClear(iArr);
                        c00672.L$0 = this;
                        list2 = list;
                        c00672.L$1 = list2;
                        c00672.L$2 = "topupTicketTask";
                        c00672.L$3 = ticketingResult2;
                        c00672.L$4 = iArr;
                        z3 = z2;
                        c00672.Z$0 = z3;
                        c00672.label = 1;
                        if (DelayKt.delay(2000L, c00672) == coroutine_suspended) {
                            return coroutine_suspended;
                        }
                        str3 = "topupTicketTask";
                        mifareTicketingV2 = this;
                        iArr2 = iArr;
                        ticketingResult = ticketingResult2;
                        str2 = str3;
                    } else {
                        list2 = list;
                        z3 = z2;
                        str2 = "topupTicketTask";
                        mifareTicketingV2 = this;
                        iArr2 = iArr;
                        ticketingResult = ticketingResult2;
                    }
                } catch (Exception e2) {
                    e = e2;
                }
            } catch (Exception e3) {
                e = e3;
                iArr = iArr3;
            }
            iArr2 = iArr;
            ticketingResult = ticketingResult2;
            ticketingResult.setCode(TicketingCode.ERROR_TOPUP_TICKET);
            ticketingResult.setReaderCode(iArr2[0]);
            StringBuilder sb = new StringBuilder("Failed topupTicket readerCode: ");
            String string = Integer.toString(ticketingResult.getReaderCode(), CharsKt.checkRadix(16));
            Intrinsics.checkNotNullExpressionValue(string, "toString(this, checkRadix(radix))");
            ticketingResult.setMessage(sb.append(string).append(", Ex: ").append(e).toString());
            return ticketingResult;
        }
        if (i != 1) {
            throw new IllegalStateException("call to 'resume' before 'invoke' with coroutine");
        }
        z3 = c00672.Z$0;
        iArr2 = (int[]) c00672.L$4;
        ticketingResult = (TicketingResult) c00672.L$3;
        str3 = (String) c00672.L$2;
        List<Gate> list3 = (List) c00672.L$1;
        mifareTicketingV2 = (MifareTicketingV2) c00672.L$0;
        try {
            ResultKt.throwOnFailure(obj);
            list2 = list3;
            str2 = str3;
        } catch (Exception e4) {
            e = e4;
        }
        MifareTicketingCallback callback = mifareTicketingV2.lib.getCallback();
        String[] strArr = new String[1];
        strArr[0] = Intrinsics.stringPlus("isMulti ", Boxing.boxBoolean(z3));
        callback.onProcessRunnning(str2, "", strArr);
        if (z3) {
            List<Gate> list4 = list2;
            ArrayList arrayList = new ArrayList(CollectionsKt.collectionSizeOrDefault(list4, 10));
            Iterator<T> it2 = list4.iterator();
            while (it2.hasNext()) {
                arrayList.add(Boxing.boxInt(((Gate) it2.next()).getKodeGate()));
            }
            ArrayList arrayList2 = arrayList;
            List<Gate> list5 = list2;
            ArrayList arrayList3 = new ArrayList(CollectionsKt.collectionSizeOrDefault(list5, 10));
            Iterator<T> it3 = list5.iterator();
            while (it3.hasNext()) {
                arrayList3.add(Boxing.boxInt(((Gate) it3.next()).getQuantity()));
            }
            mifareTicketingV2.lib.getCallback().onProcessRunnning(str2, "mddTicketingGateTopups", Intrinsics.stringPlus("Try TopUp Multi -> ", list2));
            mddMoneyLib mddLib2 = mifareTicketingV2.lib.getMddLib();
            Intrinsics.checkNotNull(mddLib2);
            if (!mddLib2.mddTicketingGateTopups(CollectionsKt.toIntArray(arrayList2), CollectionsKt.toIntArray(arrayList3), mifareTicketingV2.cSessionId, mifareTicketingV2.hostCardExtendExpirity, 1, iArr2)) {
                ticketingResult.setCode(TicketingCode.ERROR_TOPUP_TICKET);
                ticketingResult.setReaderCode(iArr2[0]);
                String string2 = Integer.toString(iArr2[0], CharsKt.checkRadix(16));
                Intrinsics.checkNotNullExpressionValue(string2, "toString(this, checkRadix(radix))");
                ticketingResult.setMessage(Intrinsics.stringPlus("Error MultiTopUp Ticket errorCode: ", string2));
                return ticketingResult;
            }
        } else {
            for (Gate gate : list2) {
                int kodeGate = gate.getKodeGate();
                int quantity = gate.getQuantity();
                mifareTicketingV2.lib.getCallback().onProcessRunnning(str2, "mddTicketingGateTopup", "Try TopUp -> kodeGate " + kodeGate + ", quantity " + quantity);
                mddMoneyLib mddLib3 = mifareTicketingV2.lib.getMddLib();
                Intrinsics.checkNotNull(mddLib3);
                if (!mddLib3.mddTicketingGateTopup(kodeGate, quantity, mifareTicketingV2.cSessionId, mifareTicketingV2.hostCardExtendExpirity, 1, iArr2)) {
                    ticketingResult.setCode(TicketingCode.ERROR_TOPUP_TICKET);
                    ticketingResult.setReaderCode(iArr2[0]);
                    StringBuilder sbAppend = new StringBuilder().append("Error TopUp kodeGate: ").append(kodeGate).append(", quantity: ").append(quantity).append(", errorCode: ");
                    String string3 = Integer.toString(iArr2[0], CharsKt.checkRadix(16));
                    Intrinsics.checkNotNullExpressionValue(string3, "toString(this, checkRadix(radix))");
                    ticketingResult.setMessage(sbAppend.append(string3).toString());
                    return ticketingResult;
                }
            }
        }
        if (mifareTicketingV2.setCardType(str2, 4, iArr2)) {
            mifareTicketingV2.raiseAppTrxCounter(str2, iArr2);
        }
        ticketingResult.setCode(TicketingCode.NO_ERROR);
        readerLib myReader = mifareTicketingV2.lib.getMyReader();
        if (myReader != null) {
            myReader.beep();
        }
        readerLib myReader2 = mifareTicketingV2.lib.getMyReader();
        if (myReader2 != null) {
            myReader2.beep();
        }
        return ticketingResult;
    }

    static Object topupTicketTask$default(MifareTicketingV2 mifareTicketingV2, List list, String str, boolean z, boolean z2, Continuation continuation, int i, Object obj) {
        if ((i & 8) != 0) {
            z2 = false;
        }
        return mifareTicketingV2.topupTicketTask(list, str, z, z2, continuation);
    }

    public final void topupBalanceCard(final String cardNumberInquiry, final int amount) {
        Intrinsics.checkNotNullParameter(cardNumberInquiry, "cardNumberInquiry");
        if (this.topupBalanceCardJob.isActive()) {
            return;
        }
        this.mExecutors.execute(new Runnable() {
            @Override
            public final void run() throws InterruptedException {
                MifareTicketingV2.m372topupBalanceCard$lambda5(this.f$0, cardNumberInquiry, amount);
            }
        });
    }

    public static final void m372topupBalanceCard$lambda5(MifareTicketingV2 mifareTicketingV2, String str, int i) throws InterruptedException {
        Intrinsics.checkNotNullParameter(mifareTicketingV2, "this$0");
        Intrinsics.checkNotNullParameter(str, "$cardNumberInquiry");
        BuildersKt__BuildersKt.runBlocking$default(null, new MifareTicketingV2$topupBalanceCard$1$1(mifareTicketingV2, str, i, null), 1, null);
    }

    public final TicketingResult topupBalanceCardTask(String cardNumberInquiry, int amount) {
        TicketingResult ticketingResult = new TicketingResult(null, 0, null, null, 15, null);
        ticketingResult.setCode(TicketingCode.ERROR_TOPUP_BALANCE);
        this.cSessionId = (int) (new Date().getTime() / ((long) 1000));
        int[] iArr = new int[1];
        try {
            if (!findCard("topupBalanceCardTask", this.fTimeOut, ticketingResult) || !getCardInfoNative("topupBalanceCardTask", iArr, ticketingResult) || !getCardType("topupBalanceCardTask", iArr, ticketingResult)) {
                return ticketingResult;
            }
            if (this.lastCard.getCardType() != 3 && this.lastCard.getCardType() != 4) {
                ticketingResult.setCode(TicketingCode.ERROR_WRONG_CARD_TYPE);
                ticketingResult.setReaderCode(OrganicDriver.ERROR_CARD_TYPE);
                ticketingResult.setMessage(Intrinsics.stringPlus("Wrong Card Type ", Integer.valueOf(this.lastCard.getCardType())));
                return ticketingResult;
            }
            if (!Intrinsics.areEqual(cardNumberInquiry, this.lastCard.getCardNumber())) {
                ticketingResult.setCode(TicketingCode.ERROR_INVALID_CARD);
                ticketingResult.setReaderCode(5);
                ticketingResult.setMessage("Invalid Card");
                return ticketingResult;
            }
            int[] iArr2 = new int[1];
            String[] strArr = new String[1];
            this.lib.getCallback().onProcessRunnning("topupBalanceCardTask", "mddTicketingBalanceTopupJNI", Intrinsics.stringPlus("Try topupBalance ", Integer.valueOf(amount)));
            mddMoneyLib mddLib = this.lib.getMddLib();
            Intrinsics.checkNotNull(mddLib);
            if (!mddLib.mddTicketingBalanceTopupJNI(this.cSessionId, amount, iArr2, strArr, iArr)) {
                ticketingResult.setCode(TicketingCode.ERROR_TOPUP_BALANCE);
                ticketingResult.setReaderCode(iArr[0]);
                String string = Integer.toString(iArr[0], CharsKt.checkRadix(16));
                Intrinsics.checkNotNullExpressionValue(string, "toString(this, checkRadix(radix))");
                ticketingResult.setMessage(Intrinsics.stringPlus("Error Topup Balance 0x", string));
                return ticketingResult;
            }
            this.lib.getCallback().onProcessRunnning("topupBalanceCardTask", "mddTicketingBalanceTopupJNI", "Success", "LastBalance " + iArr2[0] + ", Report: " + ((Object) strArr[0]));
            int balance = this.lastCard.getBalance() + amount;
            int i = iArr2[0];
            if (balance != i) {
                ticketingResult.setCode(TicketingCode.ERROR_TOPUP_BALANCE);
                ticketingResult.setReaderCode(iArr[0]);
                ticketingResult.setMessage("Result Balance Mismatch, lastcard.balance " + balance + " vs " + iArr2[0]);
                return ticketingResult;
            }
            this.lastCard.setBalance(i);
            this.lastCard.setReport(String.valueOf(strArr[0]));
            ticketingResult.setTicket(this.lastCard);
            raiseAppTrxCounter("topupBalanceCardTask", iArr);
            if (!getRegDB("topupBalanceCardTask", iArr, ticketingResult)) {
                return ticketingResult;
            }
            ticketingResult.setCode(TicketingCode.NO_ERROR);
            readerLib myReader = this.lib.getMyReader();
            if (myReader != null) {
                myReader.beep();
            }
            readerLib myReader2 = this.lib.getMyReader();
            if (myReader2 != null) {
                myReader2.beep();
            }
            return ticketingResult;
        } catch (Exception e) {
            ticketingResult.setCode(TicketingCode.ERROR_TOPUP_BALANCE);
            ticketingResult.setReaderCode(iArr[0]);
            StringBuilder sb = new StringBuilder("Failed topupBalance readerCode: ");
            String string2 = Integer.toString(ticketingResult.getReaderCode(), CharsKt.checkRadix(16));
            Intrinsics.checkNotNullExpressionValue(string2, "toString(this, checkRadix(radix))");
            ticketingResult.setMessage(sb.append(string2).append(", Ex: ").append(e).toString());
            return ticketingResult;
        }
    }

    public final void redeemTicket(final int gate, final int quantity) {
        if (this.redeemTicketJob.isActive()) {
            return;
        }
        this.mExecutors.execute(new Runnable() {
            @Override
            public final void run() throws InterruptedException {
                MifareTicketingV2.m369redeemTicket$lambda6(this.f$0, gate, quantity);
            }
        });
    }

    public static final void m369redeemTicket$lambda6(MifareTicketingV2 mifareTicketingV2, int i, int i2) throws InterruptedException {
        Intrinsics.checkNotNullParameter(mifareTicketingV2, "this$0");
        BuildersKt__BuildersKt.runBlocking$default(null, new MifareTicketingV2$redeemTicket$1$1(mifareTicketingV2, i, i2, null), 1, null);
    }

    public final TicketingResult redeemTicketTask(int gate, int quantity) {
        TicketingResult ticketingResult = new TicketingResult(null, 0, null, null, 15, null);
        ticketingResult.setCode(TicketingCode.ERROR_REDEEM_TICKET);
        this.cSessionId = (int) (new Date().getTime() / ((long) 1000));
        int[] iArr = new int[1];
        try {
            if (!findCard("redeemTicketTask", this.fTimeOut, ticketingResult) || !getCardInfoNative("redeemTicketTask", iArr, ticketingResult) || !getCardType("redeemTicketTask", iArr, ticketingResult)) {
                return ticketingResult;
            }
            if (this.lastCard.getCardType() != 3 && this.lastCard.getCardType() != 4) {
                ticketingResult.setCode(TicketingCode.ERROR_WRONG_CARD_TYPE);
                ticketingResult.setReaderCode(OrganicDriver.ERROR_CARD_TYPE);
                ticketingResult.setMessage(Intrinsics.stringPlus("Wrong Card Type ", Integer.valueOf(this.lastCard.getCardType())));
                return ticketingResult;
            }
            this.lib.getCallback().onProcessRunnning("redeemTicketTask", "mddTicketingGateRedeems", "Try GateRedeems, kodeGate: " + gate + ", qty: " + quantity);
            mddMoneyLib mddLib = this.lib.getMddLib();
            Intrinsics.checkNotNull(mddLib);
            if (!mddLib.mddTicketingGateRedeems(gate, quantity, this.cSessionId, iArr)) {
                ticketingResult.setCode(TicketingCode.ERROR_REDEEM_TICKET);
                ticketingResult.setReaderCode(iArr[0]);
                String string = Integer.toString(iArr[0], CharsKt.checkRadix(16));
                Intrinsics.checkNotNullExpressionValue(string, "toString(this, checkRadix(radix))");
                ticketingResult.setMessage(Intrinsics.stringPlus("Error Redeem Ticket 0x", string));
                return ticketingResult;
            }
            this.lib.getCallback().onProcessRunnning("redeemTicketTask", "mddTicketingGateRedeems", "Success");
            raiseAppTrxCounter("redeemTicketTask", iArr);
            ticketingResult.setCode(TicketingCode.NO_ERROR);
            readerLib myReader = this.lib.getMyReader();
            if (myReader != null) {
                myReader.beep();
            }
            readerLib myReader2 = this.lib.getMyReader();
            if (myReader2 != null) {
                myReader2.beep();
            }
            return ticketingResult;
        } catch (Exception e) {
            ticketingResult.setCode(TicketingCode.ERROR_REDEEM_TICKET);
            ticketingResult.setReaderCode(iArr[0]);
            StringBuilder sb = new StringBuilder("Failed redeemTicket readerCode: ");
            String string2 = Integer.toString(ticketingResult.getReaderCode(), CharsKt.checkRadix(16));
            Intrinsics.checkNotNullExpressionValue(string2, "toString(this, checkRadix(radix))");
            ticketingResult.setMessage(sb.append(string2).append(", Ex: ").append(e).toString());
            return ticketingResult;
        }
    }

    public final void redeemMultiTicket(final List<Gate> listTicket) {
        Intrinsics.checkNotNullParameter(listTicket, "listTicket");
        if (this.redeemTicketJob.isActive()) {
            return;
        }
        this.mExecutors.execute(new Runnable() {
            @Override
            public final void run() throws InterruptedException {
                MifareTicketingV2.m368redeemMultiTicket$lambda7(this.f$0, listTicket);
            }
        });
    }

    public static final void m368redeemMultiTicket$lambda7(MifareTicketingV2 mifareTicketingV2, List list) throws InterruptedException {
        Intrinsics.checkNotNullParameter(mifareTicketingV2, "this$0");
        Intrinsics.checkNotNullParameter(list, "$listTicket");
        BuildersKt__BuildersKt.runBlocking$default(null, new MifareTicketingV2$redeemMultiTicket$1$1(mifareTicketingV2, list, null), 1, null);
    }

    public final TicketingResult redeemMultiTicketTask(List<Gate> listTicket) {
        TicketingResult ticketingResult = new TicketingResult(null, 0, null, null, 15, null);
        ticketingResult.setCode(TicketingCode.ERROR_REDEEM_TICKET);
        this.cSessionId = (int) (new Date().getTime() / ((long) 1000));
        int i = 1;
        int[] iArr = new int[1];
        try {
            if (!findCard("redeemMultiTicketTask", this.fTimeOut, ticketingResult) || !getCardInfoNative("redeemMultiTicketTask", iArr, ticketingResult) || !getCardType("redeemMultiTicketTask", iArr, ticketingResult)) {
                return ticketingResult;
            }
            if (this.lastCard.getCardType() != 3 && this.lastCard.getCardType() != 4) {
                ticketingResult.setCode(TicketingCode.ERROR_WRONG_CARD_TYPE);
                ticketingResult.setReaderCode(OrganicDriver.ERROR_CARD_TYPE);
                ticketingResult.setMessage(Intrinsics.stringPlus("Wrong Card Type ", Integer.valueOf(this.lastCard.getCardType())));
                return ticketingResult;
            }
            for (Gate gate : listTicket) {
                MifareTicketingCallback callback = this.lib.getCallback();
                String[] strArr = new String[i];
                strArr[0] = "Try GateRedeems, kodeGate: " + gate.getKodeGate() + ", qty: " + gate.getQuantity();
                callback.onProcessRunnning("redeemMultiTicketTask", "mddTicketingGateRedeems", strArr);
                mddMoneyLib mddLib = this.lib.getMddLib();
                Intrinsics.checkNotNull(mddLib);
                if (!mddLib.mddTicketingGateRedeems(gate.getKodeGate(), gate.getQuantity(), this.cSessionId, iArr)) {
                    ticketingResult.setCode(TicketingCode.ERROR_REDEEM_TICKET);
                    ticketingResult.setReaderCode(iArr[0]);
                    String string = Integer.toString(iArr[0], CharsKt.checkRadix(16));
                    Intrinsics.checkNotNullExpressionValue(string, "toString(this, checkRadix(radix))");
                    ticketingResult.setMessage(Intrinsics.stringPlus("Error Redeem Ticket 0x", string));
                    return ticketingResult;
                }
                this.lib.getCallback().onProcessRunnning("redeemMultiTicketTask", "mddTicketingGateRedeems", "Success", "kodeGate: " + gate.getKodeGate() + ", qty: " + gate.getQuantity());
                i = 1;
            }
            this.lastCard.setListDataTicketRedeemed(listTicket);
            ticketingResult.setTicket(this.lastCard);
            raiseAppTrxCounter("redeemMultiTicketTask", iArr);
            ticketingResult.setCode(TicketingCode.NO_ERROR);
            readerLib myReader = this.lib.getMyReader();
            if (myReader != null) {
                myReader.beep();
            }
            readerLib myReader2 = this.lib.getMyReader();
            if (myReader2 != null) {
                myReader2.beep();
            }
            return ticketingResult;
        } catch (Exception e) {
            ticketingResult.setCode(TicketingCode.ERROR_REDEEM_TICKET);
            ticketingResult.setReaderCode(iArr[0]);
            StringBuilder sb = new StringBuilder("Failed redeemTicket readerCode: ");
            String string2 = Integer.toString(ticketingResult.getReaderCode(), CharsKt.checkRadix(16));
            Intrinsics.checkNotNullExpressionValue(string2, "toString(this, checkRadix(radix))");
            ticketingResult.setMessage(sb.append(string2).append(", Ex: ").append(e).toString());
            return ticketingResult;
        }
    }

    public final void deductBalanceCard(final int amount) {
        if (this.deductBalanceCardJob.isActive()) {
            return;
        }
        this.mExecutors.execute(new Runnable() {
            @Override
            public final void run() throws InterruptedException {
                MifareTicketingV2.m364deductBalanceCard$lambda9(this.f$0, amount);
            }
        });
    }

    public static final void m364deductBalanceCard$lambda9(MifareTicketingV2 mifareTicketingV2, int i) throws InterruptedException {
        Intrinsics.checkNotNullParameter(mifareTicketingV2, "this$0");
        BuildersKt__BuildersKt.runBlocking$default(null, new MifareTicketingV2$deductBalanceCard$1$1(mifareTicketingV2, i, null), 1, null);
    }

    public final TicketingResult deductBalanceCardTask(int amount) {
        TicketingResult ticketingResult = new TicketingResult(null, 0, null, null, 15, null);
        ticketingResult.setCode(TicketingCode.ERROR_DEDUCT_BALANCE);
        this.cSessionId = (int) (new Date().getTime() / ((long) 1000));
        int[] iArr = new int[1];
        try {
            if (!findCard("deductBalanceCardTask", this.fTimeOut, ticketingResult) || !getCardType("deductBalanceCardTask", iArr, ticketingResult)) {
                return ticketingResult;
            }
            if (this.lastCard.getCardType() != 3 && this.lastCard.getCardType() != 4) {
                ticketingResult.setCode(TicketingCode.ERROR_WRONG_CARD_TYPE);
                ticketingResult.setReaderCode(OrganicDriver.ERROR_CARD_TYPE);
                ticketingResult.setMessage(Intrinsics.stringPlus("Wrong Card Type ", Integer.valueOf(this.lastCard.getCardType())));
                return ticketingResult;
            }
            String[] strArr = new String[1];
            int[] iArr2 = new int[1];
            this.lib.getCallback().onProcessRunnning("deductBalanceCardTask", "mddTicketingDeductJNI", Intrinsics.stringPlus("Try Deduct ", Integer.valueOf(amount)));
            mddMoneyLib mddLib = this.lib.getMddLib();
            Intrinsics.checkNotNull(mddLib);
            if (!mddLib.mddTicketingDeductJNI(this.cSessionId, amount, iArr2, strArr, iArr)) {
                ticketingResult.setCode(TicketingCode.ERROR_DEDUCT_BALANCE);
                ticketingResult.setReaderCode(iArr[0]);
                StringBuilder sbAppend = new StringBuilder("ERROR Deduct Balance, rBalance: ").append(iArr2[0]).append(", rReport: ").append((Object) strArr[0]).append(", rc: ");
                String string = Integer.toString(iArr[0], CharsKt.checkRadix(16));
                Intrinsics.checkNotNullExpressionValue(string, "toString(this, checkRadix(radix))");
                ticketingResult.setMessage(sbAppend.append(string).toString());
                return ticketingResult;
            }
            this.lib.getCallback().onProcessRunnning("deductBalanceCardTask", "mddTicketingDeductJNI", "Success", "LastBalance " + iArr2[0] + ", Report: " + ((Object) strArr[0]));
            this.lastCard.setBalance(iArr2[0]);
            this.lastCard.setReport(String.valueOf(strArr[0]));
            ticketingResult.setTicket(this.lastCard);
            if (!getCardInfoNative("deductBalanceCardTask", iArr, ticketingResult) || !getRegDB("deductBalanceCardTask", iArr, ticketingResult)) {
                return ticketingResult;
            }
            raiseAppTrxCounter("deductBalanceCardTask", iArr);
            ticketingResult.setCode(TicketingCode.NO_ERROR);
            readerLib myReader = this.lib.getMyReader();
            if (myReader != null) {
                myReader.beep();
            }
            readerLib myReader2 = this.lib.getMyReader();
            if (myReader2 != null) {
                myReader2.beep();
            }
            return ticketingResult;
        } catch (Exception e) {
            ticketingResult.setCode(TicketingCode.ERROR_DEDUCT_BALANCE);
            ticketingResult.setReaderCode(iArr[0]);
            StringBuilder sb = new StringBuilder("Failed deductBalance readerCode: ");
            String string2 = Integer.toString(ticketingResult.getReaderCode(), CharsKt.checkRadix(16));
            Intrinsics.checkNotNullExpressionValue(string2, "toString(this, checkRadix(radix))");
            ticketingResult.setMessage(sb.append(string2).append(", Ex: ").append(e).toString());
            return ticketingResult;
        }
    }

    public final void refundCard(final boolean cashOutOnly) {
        if (this.refundCardJob.isActive()) {
            return;
        }
        this.mExecutors.execute(new Runnable() {
            @Override
            public final void run() throws InterruptedException {
                MifareTicketingV2.m370refundCard$lambda10(this.f$0, cashOutOnly);
            }
        });
    }

    public static final void m370refundCard$lambda10(MifareTicketingV2 mifareTicketingV2, boolean z) throws InterruptedException {
        Intrinsics.checkNotNullParameter(mifareTicketingV2, "this$0");
        BuildersKt__BuildersKt.runBlocking$default(null, new MifareTicketingV2$refundCard$1$1(mifareTicketingV2, z, null), 1, null);
    }

    public final TicketingResult refundCardTask(boolean cashOutOnly) {
        TicketingResult ticketingResult = new TicketingResult(null, 0, null, null, 15, null);
        ticketingResult.setCode(TicketingCode.ERROR_REFUND_CARD);
        this.cSessionId = (int) (new Date().getTime() / ((long) 1000));
        int[] iArr = new int[1];
        try {
            if (!findCard("refundCardTask", this.fTimeOut, ticketingResult) || !getCardType("refundCardTask", iArr, ticketingResult)) {
                return ticketingResult;
            }
            if (this.lastCard.getCardType() != 3 && this.lastCard.getCardType() != 4) {
                ticketingResult.setCode(TicketingCode.ERROR_WRONG_CARD_TYPE);
                ticketingResult.setReaderCode(OrganicDriver.ERROR_CARD_TYPE);
                ticketingResult.setMessage(Intrinsics.stringPlus("Wrong Card Type ", Integer.valueOf(this.lastCard.getCardType())));
                return ticketingResult;
            }
            this.lib.getCallback().onProcessRunnning("refundCardTask", "mddTicketingCardResetBalance", Intrinsics.stringPlus("Try Reset Balance, cashOutOnly = ", Boolean.valueOf(cashOutOnly)));
            mddMoneyLib mddLib = this.lib.getMddLib();
            Intrinsics.checkNotNull(mddLib);
            if (!mddLib.mddTicketingCardResetBalance(iArr)) {
                ticketingResult.setCode(TicketingCode.ERROR_REFUND_CARD);
                ticketingResult.setReaderCode(iArr[0]);
                String string = Integer.toString(ticketingResult.getReaderCode(), CharsKt.checkRadix(16));
                Intrinsics.checkNotNullExpressionValue(string, "toString(this, checkRadix(radix))");
                ticketingResult.setMessage(Intrinsics.stringPlus("Reset Balance Error ", string));
                return ticketingResult;
            }
            if (!cashOutOnly) {
                this.lib.getCallback().onProcessRunnning("refundCardTask", "mddTicketingGetClear", "Try Clear Gate");
                mddMoneyLib mddLib2 = this.lib.getMddLib();
                Intrinsics.checkNotNull(mddLib2);
                if (!mddLib2.mddTicketingGetClear(iArr)) {
                    ticketingResult.setCode(TicketingCode.ERROR_REFUND_CARD);
                    ticketingResult.setReaderCode(iArr[0]);
                    String string2 = Integer.toString(ticketingResult.getReaderCode(), CharsKt.checkRadix(16));
                    Intrinsics.checkNotNullExpressionValue(string2, "toString(this, checkRadix(radix))");
                    ticketingResult.setMessage(Intrinsics.stringPlus("Clear Ticket Error ", string2));
                    return ticketingResult;
                }
                this.lib.getCallback().onProcessRunnning("refundCardTask", "mddTicketingCardSetDeposit", "Try Set Deposit 0");
                mddMoneyLib mddLib3 = this.lib.getMddLib();
                Intrinsics.checkNotNull(mddLib3);
                if (!mddLib3.mddTicketingCardSetDeposit(0, iArr)) {
                    ticketingResult.setCode(TicketingCode.ERROR_REFUND_CARD);
                    ticketingResult.setReaderCode(iArr[0]);
                    String string3 = Integer.toString(ticketingResult.getReaderCode(), CharsKt.checkRadix(16));
                    Intrinsics.checkNotNullExpressionValue(string3, "toString(this, checkRadix(radix))");
                    ticketingResult.setMessage(Intrinsics.stringPlus("Set Deposit 0 Error ", string3));
                    return ticketingResult;
                }
                this.lastCard.setDeposit(0);
                this.lib.getCallback().onProcessRunnning("refundCardTask", "mddTicketingSetCardType", "Try Set Card Type 5");
                mddMoneyLib mddLib4 = this.lib.getMddLib();
                Intrinsics.checkNotNull(mddLib4);
                if (!mddLib4.mddTicketingSetCardType(5, iArr)) {
                    ticketingResult.setCode(TicketingCode.ERROR_REFUND_CARD);
                    ticketingResult.setReaderCode(iArr[0]);
                    String string4 = Integer.toString(ticketingResult.getReaderCode(), CharsKt.checkRadix(16));
                    Intrinsics.checkNotNullExpressionValue(string4, "toString(this, checkRadix(radix))");
                    ticketingResult.setMessage(Intrinsics.stringPlus("Clear Ticket Error ", string4));
                    return ticketingResult;
                }
                this.lastCard.setCardType(5);
            }
            if (!getCardInfoNative("refundCardTask", iArr, ticketingResult)) {
                return ticketingResult;
            }
            raiseAppTrxCounter("refundCardTask", iArr);
            ticketingResult.setCode(TicketingCode.NO_ERROR);
            readerLib myReader = this.lib.getMyReader();
            if (myReader != null) {
                myReader.beep();
            }
            readerLib myReader2 = this.lib.getMyReader();
            if (myReader2 != null) {
                myReader2.beep();
            }
            return ticketingResult;
        } catch (Exception e) {
            ticketingResult.setCode(TicketingCode.ERROR_REFUND_CARD);
            ticketingResult.setReaderCode(iArr[0]);
            StringBuilder sb = new StringBuilder("Failed refundCard readerCode: ");
            String string5 = Integer.toString(ticketingResult.getReaderCode(), CharsKt.checkRadix(16));
            Intrinsics.checkNotNullExpressionValue(string5, "toString(this, checkRadix(radix))");
            ticketingResult.setMessage(sb.append(string5).append(", Ex: ").append(e).toString());
            return ticketingResult;
        }
    }

    public final void refundDepositBalanceCard(final int amount) {
        if (this.refundDepositBalanceCardJob.isActive()) {
            return;
        }
        this.mExecutors.execute(new Runnable() {
            @Override
            public final void run() throws InterruptedException {
                MifareTicketingV2.m371refundDepositBalanceCard$lambda11(this.f$0, amount);
            }
        });
    }

    public static final void m371refundDepositBalanceCard$lambda11(MifareTicketingV2 mifareTicketingV2, int i) throws InterruptedException {
        Intrinsics.checkNotNullParameter(mifareTicketingV2, "this$0");
        BuildersKt__BuildersKt.runBlocking$default(null, new MifareTicketingV2$refundDepositBalanceCard$1$1(mifareTicketingV2, i, null), 1, null);
    }

    public final TicketingResult refundDepositBalanceCardTask(int amount) {
        TicketingResult ticketingResult = new TicketingResult(null, 0, null, null, 15, null);
        ticketingResult.setCode(TicketingCode.ERROR_REFUND_DEPOSIT_BALANCE_CARD);
        this.cSessionId = (int) (new Date().getTime() / ((long) 1000));
        int[] iArr = new int[1];
        try {
            if (!findCard("refundDepositBalanceCardTask", this.fTimeOut, ticketingResult) || !getCardType("refundDepositBalanceCardTask", iArr, ticketingResult)) {
                return ticketingResult;
            }
            if (this.lastCard.getCardType() != 3 && this.lastCard.getCardType() != 4) {
                ticketingResult.setCode(TicketingCode.ERROR_WRONG_CARD_TYPE);
                ticketingResult.setReaderCode(OrganicDriver.ERROR_CARD_TYPE);
                ticketingResult.setMessage(Intrinsics.stringPlus("Wrong Card Type ", Integer.valueOf(this.lastCard.getCardType())));
                return ticketingResult;
            }
            String[] strArr = new String[1];
            int[] iArr2 = {this.lastCard.getBalance()};
            this.lib.getCallback().onProcessRunnning("refundDepositBalanceCardTask", "mddTicketingBalanceTopupJNI", "Try Balance Topup amount " + amount + ", balance " + iArr2[0]);
            mddMoneyLib mddLib = this.lib.getMddLib();
            Intrinsics.checkNotNull(mddLib);
            if (!mddLib.mddTicketingBalanceTopupJNI(this.cSessionId, amount, iArr2, strArr, iArr)) {
                ticketingResult.setCode(TicketingCode.ERROR_REFUND_CARD);
                ticketingResult.setReaderCode(iArr[0]);
                String string = Integer.toString(ticketingResult.getReaderCode(), CharsKt.checkRadix(16));
                Intrinsics.checkNotNullExpressionValue(string, "toString(this, checkRadix(radix))");
                ticketingResult.setMessage(Intrinsics.stringPlus("Reset Balance Error ", string));
                return ticketingResult;
            }
            this.lib.getCallback().onProcessRunnning("refundDepositBalanceCardTask", "mddTicketingBalanceTopupJNI", "Success", "LastBalance " + iArr2[0] + ", Report: " + ((Object) strArr[0]));
            this.lastCard.setBalance(iArr2[0]);
            this.lastCard.setReport(String.valueOf(strArr[0]));
            ticketingResult.setTicket(this.lastCard);
            if (!getCardInfoNative("refundDepositBalanceCardTask", iArr, ticketingResult)) {
                return ticketingResult;
            }
            raiseAppTrxCounter("refundDepositBalanceCardTask", iArr);
            if (!getRegDB("refundDepositBalanceCardTask", iArr, ticketingResult)) {
                return ticketingResult;
            }
            ticketingResult.setCode(TicketingCode.NO_ERROR);
            readerLib myReader = this.lib.getMyReader();
            if (myReader != null) {
                myReader.beep();
            }
            readerLib myReader2 = this.lib.getMyReader();
            if (myReader2 != null) {
                myReader2.beep();
            }
            return ticketingResult;
        } catch (Exception e) {
            ticketingResult.setCode(TicketingCode.ERROR_REFUND_DEPOSIT_BALANCE_CARD);
            ticketingResult.setReaderCode(iArr[0]);
            StringBuilder sb = new StringBuilder("Failed refundDepositBalanceCard readerCode: ");
            String string2 = Integer.toString(ticketingResult.getReaderCode(), CharsKt.checkRadix(16));
            Intrinsics.checkNotNullExpressionValue(string2, "toString(this, checkRadix(radix))");
            ticketingResult.setMessage(sb.append(string2).append(", Ex: ").append(e).toString());
            return ticketingResult;
        }
    }

    public final void readMifareCardAllBlock() {
        if (this.readMifareCardAllBlockJob.isActive()) {
            return;
        }
        this.mExecutors.execute(new Runnable() {
            @Override
            public final void run() throws InterruptedException {
                MifareTicketingV2.m367readMifareCardAllBlock$lambda12(this.f$0);
            }
        });
    }

    public static final void m367readMifareCardAllBlock$lambda12(MifareTicketingV2 mifareTicketingV2) throws InterruptedException {
        Intrinsics.checkNotNullParameter(mifareTicketingV2, "this$0");
        BuildersKt__BuildersKt.runBlocking$default(null, new MifareTicketingV2$readMifareCardAllBlock$1$1(mifareTicketingV2, null), 1, null);
    }

    public final TicketingResult readMifareCardAllBlockTask() {
        TicketingResult ticketingResult = new TicketingResult(null, 0, null, null, 15, null);
        ticketingResult.setCode(TicketingCode.ERROR_UNKNOWN);
        this.cSessionId = (int) (new Date().getTime() / ((long) 1000));
        int i = 1;
        int[] iArr = new int[1];
        try {
            LinkedHashMap linkedHashMap = new LinkedHashMap();
            if (!findCard("readMifareCardAllBlockTask", this.fTimeOut, ticketingResult)) {
                return ticketingResult;
            }
            byte[] bArr = new byte[16];
            byte[] bArr2 = new byte[16];
            byte[] bArr3 = {-1, -1, -1, -1, -1, -1};
            byte[] bArr4 = new byte[16];
            int i2 = 1;
            while (i2 < 63) {
                int i3 = i2 + 1;
                MifareTicketingCallback callback = this.lib.getCallback();
                String[] strArr = new String[i];
                strArr[0] = "AUTH BLOCK[" + i2 + ']';
                callback.onProcessRunnning("readMifareCardAllBlockTask", "mifareAuth", strArr);
                readerLib myReader = this.lib.getMyReader();
                Intrinsics.checkNotNull(myReader);
                byte[] bArr5 = bArr2;
                int i4 = i2;
                byte[] bArr6 = bArr4;
                byte[] bArr7 = bArr3;
                if (myReader.mifareAuth(bArr2[0], (byte) 0, bArr3, (byte) 6, bArr6, (byte) 16, iArr)) {
                    this.lib.getCallback().onProcessRunnning("readMifareCardAllBlockTask", "mifareRead", Intrinsics.stringPlus("TRY READ BLOCK ", Integer.valueOf(i4)));
                    readerLib myReader2 = this.lib.getMyReader();
                    Intrinsics.checkNotNull(myReader2);
                    byte b = (byte) i4;
                    if (myReader2.mifareRead(b, bArr, iArr)) {
                        this.lib.getCallback().onProcessRunnning("readMifareCardAllBlockTask", "mifareRead", "READ BLOCK[" + i4 + "] -> " + ((Object) utilsLib.ByteArrayToHexString(bArr)));
                        linkedHashMap.put(Byte.valueOf(b), bArr.clone());
                        bArr4 = bArr6;
                        bArr3 = bArr7;
                        i = 1;
                        i2 = i3;
                        bArr2 = bArr5;
                    }
                }
                return ticketingResult;
            }
            readerLib myReader3 = this.lib.getMyReader();
            if (myReader3 != null) {
                myReader3.beep();
            }
            readerLib myReader4 = this.lib.getMyReader();
            if (myReader4 != null) {
                myReader4.beep();
            }
            return ticketingResult;
        } catch (Exception e) {
            ticketingResult.setCode(TicketingCode.ERROR_UNKNOWN);
            ticketingResult.setReaderCode(iArr[0]);
            StringBuilder sb = new StringBuilder("Failed readerCode: ");
            String string = Integer.toString(ticketingResult.getReaderCode(), CharsKt.checkRadix(16));
            Intrinsics.checkNotNullExpressionValue(string, "toString(this, checkRadix(radix))");
            ticketingResult.setMessage(sb.append(string).append(", Ex: ").append(e).toString());
            return ticketingResult;
        }
    }
}
