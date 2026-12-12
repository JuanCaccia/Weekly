package com.example.weekly.ui.dialogs;

import android.os.Bundle;
import android.view.LayoutInflater;
import android.view.View;
import android.view.ViewGroup;
import android.widget.Button;
import android.widget.TextView;

import androidx.annotation.NonNull;
import androidx.annotation.Nullable;

import com.example.weekly.R;
import com.example.weekly.domain.Task;
import com.google.android.material.bottomsheet.BottomSheetDialogFragment;

public class TaskOptionsBottomSheet extends BottomSheetDialogFragment {

    public static final String REQUEST_KEY = "task_options_result";
    public static final String RESULT_ACTION = "action";
    public static final String RESULT_TASK_ID = "task_id";
    public static final String ACTION_EDIT = "edit";
    public static final String ACTION_TOGGLE = "toggle";
    public static final String ACTION_DELETE = "delete";

    private static final String ARG_TASK_ID = "arg_task_id";
    private static final String ARG_TITLE = "arg_title";
    private static final String ARG_HAS_PRIORITY = "arg_has_priority";
    private static final String ARG_IS_COMPLETED = "arg_is_completed";

    public TaskOptionsBottomSheet() {
        // Constructor vacío requerido por Android para recreación de fragmentos
    }

    public static TaskOptionsBottomSheet newInstance(@NonNull Task task) {
        TaskOptionsBottomSheet sheet = new TaskOptionsBottomSheet();
        Bundle args = new Bundle();
        args.putLong(ARG_TASK_ID, task.id != null ? task.id : -1L);
        args.putString(ARG_TITLE, task.getTitle());
        args.putBoolean(ARG_HAS_PRIORITY, task.getPriority() != null);
        args.putBoolean(ARG_IS_COMPLETED, task.isCompletada());
        sheet.setArguments(args);
        return sheet;
    }

    @Nullable
    @Override
    public View onCreateView(@NonNull LayoutInflater inflater, @Nullable ViewGroup container, @Nullable Bundle savedInstanceState) {
        return inflater.inflate(R.layout.layout_task_options, container, false);
    }

    @Override
    public void onViewCreated(@NonNull View view, @Nullable Bundle savedInstanceState) {
        super.onViewCreated(view, savedInstanceState);

        Bundle args = getArguments();
        if (args == null) {
            dismiss();
            return;
        }

        long taskId = args.getLong(ARG_TASK_ID, -1L);
        String title = args.getString(ARG_TITLE, "");
        boolean hasPriority = args.getBoolean(ARG_HAS_PRIORITY, false);
        boolean isCompleted = args.getBoolean(ARG_IS_COMPLETED, false);

        TextView textTitle = view.findViewById(R.id.textTaskTitle);
        Button btnComplete = view.findViewById(R.id.btnCompleteTask);
        Button btnEdit = view.findViewById(R.id.btnEditTask);
        Button btnDelete = view.findViewById(R.id.btnDeleteTask);

        textTitle.setText(title);

        if (!hasPriority) {
            btnComplete.setVisibility(View.GONE);
        } else {
            btnComplete.setText(isCompleted ? "MARCAR COMO PENDIENTE" : "MARCAR COMO COMPLETADA");
            btnComplete.setOnClickListener(v -> sendResultAndDismiss(ACTION_TOGGLE, taskId));
        }

        btnEdit.setOnClickListener(v -> sendResultAndDismiss(ACTION_EDIT, taskId));
        btnDelete.setOnClickListener(v -> sendResultAndDismiss(ACTION_DELETE, taskId));
    }

    private void sendResultAndDismiss(String action, long taskId) {
        Bundle result = new Bundle();
        result.putString(RESULT_ACTION, action);
        result.putLong(RESULT_TASK_ID, taskId);
        getParentFragmentManager().setFragmentResult(REQUEST_KEY, result);
        dismiss();
    }
}
