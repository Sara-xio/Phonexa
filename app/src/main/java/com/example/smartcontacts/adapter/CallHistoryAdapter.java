package com.example.smartcontacts.adapter;

import android.content.Context;
import android.provider.CallLog;
import android.text.format.DateUtils;
import android.view.LayoutInflater;
import android.view.View;
import android.view.ViewGroup;

import androidx.annotation.NonNull;
import androidx.core.content.ContextCompat;
import androidx.recyclerview.widget.DiffUtil;
import androidx.recyclerview.widget.ListAdapter;
import androidx.recyclerview.widget.RecyclerView;

import com.example.smartcontacts.R;
import com.example.smartcontacts.databinding.ItemCallHistoryBinding;
import com.example.smartcontacts.model.CallHistoryModel;
import com.google.android.material.color.MaterialColors;

import java.util.Locale;
import java.util.Objects;

/**
 * RecyclerView adapter for recent device call history entries.
 */
public class CallHistoryAdapter
        extends ListAdapter<CallHistoryModel, CallHistoryAdapter.CallHistoryViewHolder> {

    public interface OnCallHistoryInteractionListener {
        void onCallItemClick(@NonNull CallHistoryModel callItem);

        void onCallBackClick(@NonNull CallHistoryModel callItem);
    }

    private final OnCallHistoryInteractionListener listener;

    private static final DiffUtil.ItemCallback<CallHistoryModel> DIFF_CALLBACK =
            new DiffUtil.ItemCallback<CallHistoryModel>() {
                @Override
                public boolean areItemsTheSame(
                        @NonNull CallHistoryModel oldItem,
                        @NonNull CallHistoryModel newItem
                ) {
                    return oldItem.getId() == newItem.getId()
                            && oldItem.getTimestampMillis() == newItem.getTimestampMillis();
                }

                @Override
                public boolean areContentsTheSame(
                        @NonNull CallHistoryModel oldItem,
                        @NonNull CallHistoryModel newItem
                ) {
                    return Objects.equals(oldItem.getContactName(), newItem.getContactName())
                            && Objects.equals(oldItem.getPhoneNumber(), newItem.getPhoneNumber())
                            && oldItem.getCallType() == newItem.getCallType()
                            && oldItem.isSpam() == newItem.isSpam()
                            && oldItem.isBlocked() == newItem.isBlocked();
                }
            };

    public CallHistoryAdapter(@NonNull OnCallHistoryInteractionListener listener) {
        super(DIFF_CALLBACK);
        this.listener = listener;
    }

    @NonNull
    @Override
    public CallHistoryViewHolder onCreateViewHolder(@NonNull ViewGroup parent, int viewType) {
        ItemCallHistoryBinding binding = ItemCallHistoryBinding.inflate(
                LayoutInflater.from(parent.getContext()), parent, false);
        return new CallHistoryViewHolder(binding);
    }

    @Override
    public void onBindViewHolder(@NonNull CallHistoryViewHolder holder, int position) {
        holder.bind(getItem(position));
    }

    class CallHistoryViewHolder extends RecyclerView.ViewHolder {
        private final ItemCallHistoryBinding binding;

        CallHistoryViewHolder(@NonNull ItemCallHistoryBinding binding) {
            super(binding.getRoot());
            this.binding = binding;
        }

        void bind(@NonNull CallHistoryModel item) {
            Context context = binding.getRoot().getContext();
            String unknown = context.getString(R.string.unknown_caller);
            binding.tvCallerName.setText(item.getDisplayName(unknown));
            binding.tvCallerInitials.setText(item.getInitials());

            if (item.isBlocked()) {
                binding.tvCallBadge.setVisibility(View.VISIBLE);
                binding.tvCallBadge.setText(R.string.badge_blocked);
            } else if (item.isSpam()) {
                binding.tvCallBadge.setVisibility(View.VISIBLE);
                binding.tvCallBadge.setText(R.string.badge_spam);
            } else {
                binding.tvCallBadge.setVisibility(View.GONE);
            }

            int typeIconRes;
            int typeTintRes;
            int typeLabelRes;
            switch (item.getCallType()) {
                case CallLog.Calls.OUTGOING_TYPE:
                    typeIconRes = R.drawable.ic_call_outgoing;
                    typeTintRes = R.color.brand_primary;
                    typeLabelRes = R.string.call_type_outgoing;
                    break;
                case CallLog.Calls.MISSED_TYPE:
                    typeIconRes = R.drawable.ic_call_missed;
                    typeTintRes = R.color.spam_red;
                    typeLabelRes = R.string.call_type_missed;
                    break;
                case CallLog.Calls.REJECTED_TYPE:
                    typeIconRes = R.drawable.ic_call_missed;
                    typeTintRes = R.color.warning_amber;
                    typeLabelRes = R.string.call_type_rejected;
                    break;
                case CallLog.Calls.BLOCKED_TYPE:
                    typeIconRes = R.drawable.ic_call_blocked;
                    typeTintRes = R.color.spam_red;
                    typeLabelRes = R.string.call_type_blocked;
                    break;
                case CallLog.Calls.INCOMING_TYPE:
                default:
                    typeIconRes = R.drawable.ic_call_incoming;
                    typeTintRes = R.color.call_green;
                    typeLabelRes = R.string.call_type_incoming;
                    break;
            }

            binding.ivCallType.setImageResource(typeIconRes);
            binding.ivCallType.setColorFilter(ContextCompat.getColor(context, typeTintRes));

            boolean isMissedOrRejected = item.getCallType() == CallLog.Calls.MISSED_TYPE
                    || item.getCallType() == CallLog.Calls.REJECTED_TYPE;
            int defaultNameColor = MaterialColors.getColor(
                    binding.tvCallerName,
                    com.google.android.material.R.attr.colorOnSurface
            );
            binding.tvCallerName.setTextColor(
                    isMissedOrRejected
                            ? ContextCompat.getColor(context, R.color.spam_red)
                            : defaultNameColor
            );

            CharSequence relativeTime = DateUtils.getRelativeTimeSpanString(
                    item.getTimestampMillis(),
                    System.currentTimeMillis(),
                    DateUtils.MINUTE_IN_MILLIS,
                    DateUtils.FORMAT_ABBREV_RELATIVE
            );

            String meta = context.getString(typeLabelRes) + " • " + relativeTime;
            if (item.getDurationSeconds() > 0) {
                meta = meta + " • " + formatDuration(item.getDurationSeconds());
            }
            binding.tvCallMeta.setText(meta);

            binding.getRoot().setOnClickListener(v -> listener.onCallItemClick(item));
            binding.btnCallBack.setOnClickListener(v -> listener.onCallBackClick(item));
        }

        private String formatDuration(long seconds) {
            long mins = seconds / 60;
            long secs = seconds % 60;
            if (mins > 0) {
                return String.format(Locale.getDefault(), "%dm %ds", mins, secs);
            }
            return String.format(Locale.getDefault(), "%ds", secs);
        }
    }
}
