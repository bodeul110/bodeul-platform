package com.example.bodeul.debug;

import android.content.Intent;
import android.net.Uri;
import com.example.bodeul.data.*;
import com.example.bodeul.ui.manager.ManagerDocumentRegistrationActivity;

/** 실제 화면에 합성 저장소를 주입하며 외부 파일 열기·화면 이동만 계측한다. */
public final class ManagerDocumentsFigmaPreviewActivity extends ManagerDocumentRegistrationActivity {
    static AuthRepository auth;
    static ManagerRepository repository;
    static ManagerDocumentStorageUploader uploader;
    static ManagerDocumentPreviewResolver resolver;
    static String[] pickerMimeTypes;
    static Uri cameraOutput;
    static int pickerCount, openedPreviews;
    int optionalPickerCode = -1;
    static Intent lastNavigation;
    @Override protected AuthRepository provideAuthRepository() { return auth; }
    @Override protected ManagerRepository provideManagerRepository() { return repository; }
    @Override protected ManagerDocumentStorageUploader provideStorageUploader() { return uploader; }
    @Override protected ManagerDocumentPreviewResolver providePreviewResolver() { return resolver; }
    @Override protected void launchDocumentPicker(String[] mimeTypes) { pickerMimeTypes = mimeTypes; pickerCount++; }
    @Override protected void launchGallery() { pickerCount++; }
    @Override protected void launchCamera(Uri output) { cameraOutput = output; }
    public void deliverCamera(boolean success) { handleCapture(success); }
    @Override protected boolean openDocumentPreview(Uri uri, String contentType) { openedPreviews++; return true; }
    public void deliverFile(Uri uri) { handleDocumentPicked(uri); }
    @Override public void startActivityForResult(Intent intent, int code, android.os.Bundle options) {
        if (!Intent.ACTION_GET_CONTENT.equals(intent.getAction())) throw new IllegalStateException("외부 실행 금지");
        optionalPickerCode = code;
    }
    @Override public void startActivity(Intent intent) { lastNavigation = intent; }
}
