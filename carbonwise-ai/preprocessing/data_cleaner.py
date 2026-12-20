
import pandas as pd
import numpy as np


class DataCleaner:

    def clean_carbon_data(self, df):

        df = df.copy()

        df["timestamp"] = pd.to_datetime(df["timestamp"])

        df = df.sort_values("timestamp")

        df = df.drop_duplicates(subset=["timestamp"])

        # Reindex onto a continuous hourly clock grid so missing hours stay as NaN
        # rows instead of being bridged by lag/rolling/target shifts.
        if not df.empty:
            df = df.set_index("timestamp")
            hourly_index = pd.date_range(
                df.index.min(), df.index.max(), freq="h"
            )
            df = df.reindex(hourly_index)
            df.index.name = "timestamp"
            df = df.reset_index()

        for col in ("intensity", "temperature", "humidity"):
            if col in df.columns:
                df[col] = pd.to_numeric(df[col], errors="coerce")

        df.loc[
            ~df["intensity"].between(50, 800),
            "intensity"
        ] = np.nan

        # Do NOT drop rows with NaN intensity here; FeatureEngineer relies on
        # preserved hourly timestamps to avoid crossing gaps when shifting.
        return df.reset_index(drop=True)


class FeatureEngineer:

    def create_time_features(self, df):

        df = df.copy()

        df["timestamp"] = pd.to_datetime(df["timestamp"])

        df["hour"] = df["timestamp"].dt.hour

        df["day_of_week"] = df["timestamp"].dt.dayofweek

        df["month"] = df["timestamp"].dt.month

        df["is_weekend"] = (
            df["day_of_week"] >= 5
        ).astype(int)

        return df

    def create_lag_features(self, df):

        df = df.copy()

        df["intensity_lag_1"] = df["intensity"].shift(1)

        df["intensity_lag_6"] = df["intensity"].shift(6)

        df["intensity_lag_24"] = df["intensity"].shift(24)

        df["intensity_rolling_6h"] = (
            df["intensity"]
            .shift(1)
            .rolling(window=6, min_periods=6)
            .mean()
        )

        return df

    def create_target(self, df):

        df = df.copy()

        df["target_next_hour"] = df["intensity"].shift(-1)

        return df
