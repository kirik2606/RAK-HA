package ru.rak.ha;

import android.content.Context;

/** Full edition keeps the existing confirmed SMS transport; composer is a store-only feature. */
final class StoreSmsComposer {
 private StoreSmsComposer(){}
 static void open(Context ignored,String number,String body){}
}
